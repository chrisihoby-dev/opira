package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheReader
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheWriter
import org.opira.book.application.ports.outbound.errorFixer.FixQuotaGate
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.ports.outbound.errorFixer.QuotaDecision
import org.opira.book.application.usecase.errorFixer.proposeBookFix
import org.opira.book.application.usecase.errorFixer.proposeBookFixWithinLimits
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.QuotaLimit
import org.opira.book.domain.model.book.model.cacheKey

private const val RETRY_AFTER_SECONDS = 42L
private val book = BookToFix(id = "OL1W", title = "T", authors = listOf("A B"), description = null, isbn = "9780306406157", cover = "https://example.com/c.png")

private val proposal = BookFixResponse.Success(
    FixProposal(FixedBook(id = "OL1W"), filled = emptyMap(), stillMissing = emptySet()),
)

/** A cache that remembers in a map, and counts how it was used. */
private class MapCache : FixProposalCacheReader, FixProposalCacheWriter {
    val stored = mutableMapOf<String, BookFixResponse>()
    override suspend fun invoke(key: String): BookFixResponse? = stored[key]
    override suspend fun invoke(key: String, response: BookFixResponse) {
        stored[key] = response
    }
}

private class CountingGate(private val decision: QuotaDecision = QuotaDecision.Allowed) : FixQuotaGate {
    var calls = 0
    var lastAdmin: String? = null
    override suspend fun invoke(adminId: String): QuotaDecision {
        calls++
        lastAdmin = adminId
        return decision
    }
}

private suspend fun run(
    gate: FixQuotaGate,
    cache: MapCache,
    target: BookToFix = book,
    propose: suspend (BookToFix) -> BookFixResponse,
): BookFixResponse = proposeBookFixWithinLimits(
    adminId = "admin-1", book = target, propose = propose, gate = gate, cached = cache, remember = cache,
)

class ProposeBookFixWithinLimitsTest : BehaviorSpec({

    Given("an admin within the limits and an empty cache") {
        val gate = CountingGate()
        val cache = MapCache()

        When("a proposal is requested") {
            var proposals = 0
            val response = run(gate, cache) { proposals++; proposal }

            Then("the quota is spent once for that admin, the proposal is made and remembered") {
                gate.calls shouldBe 1
                gate.lastAdmin shouldBe "admin-1"
                proposals shouldBe 1
                response shouldBe proposal
                cache.stored[book.cacheKey()] shouldBe proposal
            }
        }

        When("the same unchanged record is requested again") {
            var proposals = 0
            val response = run(gate, cache) { proposals++; proposal }

            Then("it is served from the cache: nothing is proposed again and no quota is spent") {
                proposals shouldBe 0
                gate.calls shouldBe 1
                response shouldBe proposal
            }
        }

        When("the record was edited in the meantime") {
            var proposals = 0
            run(gate, cache, book.copy(description = "now there is one")) { proposals++; proposal }

            Then("the old proposal is not reused") {
                proposals shouldBe 1
                book.cacheKey() shouldNotBe book.copy(description = "now there is one").cacheKey()
            }
        }
    }

    Given("an admin over the limit") {
        val gate = CountingGate(QuotaDecision.Rejected(QuotaLimit.PER_ADMIN_PER_MINUTE, RETRY_AFTER_SECONDS))
        val cache = MapCache()

        When("a proposal is requested") {
            var proposals = 0
            val response = run(gate, cache) { proposals++; proposal }

            Then("it is refused before anything is looked up or asked, and says when to retry") {
                proposals shouldBe 0
                response.shouldBeInstanceOf<BookFixResponse.QuotaExceeded> {
                    it.limit shouldBe QuotaLimit.PER_ADMIN_PER_MINUTE
                    it.retryAfterSeconds shouldBe RETRY_AFTER_SECONDS
                }
                cache.stored shouldBe emptyMap()
            }
        }

        When("the answer is already cached") {
            val warm = MapCache().also { it.stored[book.cacheKey()] = proposal }
            val untouchedGate = CountingGate(QuotaDecision.Rejected(QuotaLimit.GLOBAL_PER_DAY, RETRY_AFTER_SECONDS))
            val response = run(untouchedGate, warm) { error("must not be called") }

            Then("a cache hit is served even over the limit, because it costs nothing") {
                response shouldBe proposal
                untouchedGate.calls shouldBe 0
            }
        }
    }

    Given("answers that a retry could improve") {
        val answers = mapOf(
            "an external failure" to BookFixResponse.ExternalFailure("500", "down"),
            "a proposal made while a source was down" to BookFixResponse.Success(
                FixProposal(FixedBook(id = "OL1W"), emptyMap(), emptySet(), degraded = true),
            ),
            "a model answer with nothing usable" to BookFixResponse.NoProposal(
                NoProposalReason.NO_USABLE_SUGGESTION, setOf(MissingField.DESCRIPTION),
            ),
            "a degraded refusal" to BookFixResponse.NoProposal(
                NoProposalReason.NOT_FIXABLE, setOf(MissingField.COVER), degraded = true,
            ),
        )

        answers.forEach { (name, answer) ->
            When("the answer is $name") {
                val cache = MapCache()
                run(CountingGate(), cache) { answer }

                Then("it is not remembered") {
                    cache.stored shouldBe emptyMap()
                }
            }
        }
    }

    Given("answers a retry would not change") {
        When("nothing can be fixed automatically") {
            val cache = MapCache()
            val answer = BookFixResponse.NoProposal(NoProposalReason.NOT_FIXABLE, setOf(MissingField.COVER))
            run(CountingGate(), cache) { answer }

            Then("it is remembered, so the catalogs are not asked again for it") {
                cache.stored[book.cacheKey()] shouldBe answer
            }
        }
    }

    Given("the real pipeline under the limits") {
        When("the lookup was partly unavailable") {
            val cache = MapCache()
            val lookup = BookMetadataLookup { LookupResult(warnings = listOf("Google Books is unavailable; this proposal does not use it.")) }
            val model = MissingFieldsFiller { _, _ -> FillerResponse.Suggestion(description = "Model text") }
            val response = run(CountingGate(), cache, book) { stored -> proposeBookFix(book = stored, lookup = lookup, fill = model) }

            Then("the proposal is marked degraded and is not remembered") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.degraded shouldBe true }
                cache.stored shouldBe emptyMap()
            }
        }

        When("everything answered") {
            val cache = MapCache()
            val lookup = BookMetadataLookup { LookupResult() }
            val model = MissingFieldsFiller { _, _ -> FillerResponse.Suggestion(description = "Model text") }
            val response = run(CountingGate(), cache, book) { stored -> proposeBookFix(book = stored, lookup = lookup, fill = model) }

            Then("the proposal is not degraded and is remembered") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.degraded shouldBe false }
                cache.stored.size shouldBe 1
            }
        }
    }
})
