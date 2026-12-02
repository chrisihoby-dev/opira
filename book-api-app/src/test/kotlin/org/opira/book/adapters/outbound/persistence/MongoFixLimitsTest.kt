package org.opira.book.adapters.outbound.persistence

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import java.util.Date
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.bson.Document
import org.opira.book.application.ports.outbound.errorFixer.QuotaDecision
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.QuotaLimit
import org.opira.bookapi.application.adapters.outbound.persistence.FixQuotaLimits
import org.opira.bookapi.application.adapters.outbound.persistence.MongoFixProposalCache
import org.opira.bookapi.application.adapters.outbound.persistence.MongoFixQuotaGate
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val TEST_DB_NAME = "book-fix-limits-test-db"
private const val MINUTE_MS = 60_000L
private const val DAY_MS = 86_400_000L
private const val PER_ADMIN_LIMIT = 3
private const val GLOBAL_LIMIT = 5
private const val PARALLEL_REQUESTS = 24
private const val PARALLEL_ALLOWED = 7

private val proposal = BookFixResponse.Success(
    FixProposal(
        book = FixedBook(id = "OL1W", title = "T", description = "Text", authors = listOf("Ann Lee"), isbn = "9780306406157"),
        filled = mapOf(
            MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI),
            MissingField.ISBN to FieldProvenance(FieldOrigin.LOOKUP, "Google Books (vol1)"),
        ),
        stillMissing = setOf(MissingField.COVER),
        warnings = listOf("Cover not found."),
    ),
)

class MongoFixLimitsTest : BehaviorSpec({

    val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(mongoDBContainer))

    val database = createMongoDatabase("mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(MONGO_PORT)}", TEST_DB_NAME)

    // A day boundary plus ten seconds: one minute window, one day window, easy retry arithmetic.
    val dayStart = 20_000L * DAY_MS
    var now = dayStart + 10_000L
    val clock = { now }

    Given("limits of $PER_ADMIN_LIMIT requests per admin per minute and $GLOBAL_LIMIT per day") {
        val gate = MongoFixQuotaGate(database, FixQuotaLimits(PER_ADMIN_LIMIT, GLOBAL_LIMIT), clock)

        When("one admin keeps asking within the same minute") {
            val decisions = List(PER_ADMIN_LIMIT + 1) { gate("admin-a") }

            Then("the first requests pass and the next is refused until the minute ends") {
                decisions.take(PER_ADMIN_LIMIT) shouldBe List(PER_ADMIN_LIMIT) { QuotaDecision.Allowed }
                decisions.last() shouldBe QuotaDecision.Rejected(QuotaLimit.PER_ADMIN_PER_MINUTE, 50)
            }
        }

        When("another admin asks, until all admins together have used the day's allowance") {
            val second = List(GLOBAL_LIMIT - PER_ADMIN_LIMIT) { gate("admin-b") }
            val overTheDay = gate("admin-b")

            Then("their own minute counter is separate, and the daily allowance is shared") {
                second shouldBe List(GLOBAL_LIMIT - PER_ADMIN_LIMIT) { QuotaDecision.Allowed }
                overTheDay shouldBe QuotaDecision.Rejected(QuotaLimit.GLOBAL_PER_DAY, (DAY_MS - 10_000L) / 1_000L)
            }
        }

        When("the next minute starts") {
            now += MINUTE_MS
            val decision = gate("admin-a")

            Then("the per-minute window has reset, but the day's allowance is still used up") {
                decision shouldBe QuotaDecision.Rejected(QuotaLimit.GLOBAL_PER_DAY, (DAY_MS - 10_000L - MINUTE_MS) / 1_000L)
            }
        }

        When("the next day starts") {
            now = dayStart + DAY_MS + 5_000L
            val decision = gate("admin-a")

            Then("a new day's allowance is available") {
                decision shouldBe QuotaDecision.Allowed
            }
        }
    }

    Given("many requests arriving at once, as from several pods") {
        now = dayStart + 3 * DAY_MS
        val gate = MongoFixQuotaGate(database, FixQuotaLimits(PARALLEL_ALLOWED, Int.MAX_VALUE), clock)

        When("$PARALLEL_REQUESTS requests race for the same counter") {
            val decisions = coroutineScope { List(PARALLEL_REQUESTS) { async { gate("racing-admin") } }.awaitAll() }

            Then("exactly the allowed number pass, even though the counter did not exist yet") {
                decisions.count { it == QuotaDecision.Allowed } shouldBe PARALLEL_ALLOWED
                decisions.count { it is QuotaDecision.Rejected } shouldBe PARALLEL_REQUESTS - PARALLEL_ALLOWED
            }
        }
    }

    Given("a proposal cache that keeps entries for ten minutes") {
        now = dayStart + 10 * DAY_MS
        val cache = MongoFixProposalCache(database, 10.minutes, clock)

        When("a proposal is remembered") {
            cache("record-1", proposal)

            Then("the same key returns an identical proposal, with its provenance") {
                cache("record-1") shouldBe proposal
            }

            Then("another key (a changed record) finds nothing") {
                cache("record-1-edited") shouldBe null
            }
        }

        When("a 'no proposal' answer is remembered") {
            val answer = BookFixResponse.NoProposal(NoProposalReason.NOT_FIXABLE, setOf(MissingField.COVER), listOf("Cover not found."))
            cache("record-2", answer)

            Then("it comes back as it was") {
                cache("record-2") shouldBe answer
            }
        }

        When("a failure or a refusal is offered") {
            cache("record-3", BookFixResponse.ExternalFailure("500", "down"))
            cache("record-4", BookFixResponse.QuotaExceeded(QuotaLimit.GLOBAL_PER_DAY, 1))

            Then("nothing is stored") {
                cache("record-3") shouldBe null
                cache("record-4") shouldBe null
            }
        }

        When("the entry is older than the time to live") {
            cache("record-5", proposal)
            now += 10 * MINUTE_MS + 1

            Then("it is ignored, even though the database has not swept it yet") {
                cache("record-5") shouldBe null
            }
        }

        When("a stored entry cannot be read") {
            cache("record-6", proposal)
            val entries = database.getCollection<Document>("book_fix_cache")
            entries.updateMany(Document(), Document("\$set", Document("payload", "{ not json").append("expireAt", Date(now + MINUTE_MS))))

            Then("it is a miss, not an error") {
                cache("record-6") shouldBe null
            }
        }
    }
})
