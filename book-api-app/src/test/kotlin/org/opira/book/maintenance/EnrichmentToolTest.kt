package org.opira.book.maintenance

import arrow.core.Either
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.outbound.lookup.LookupHttpException
import org.opira.bookapi.maintenance.enrichment.EnrichmentCommand
import org.opira.bookapi.maintenance.enrichment.EnrichmentFilter
import org.opira.bookapi.maintenance.enrichment.EnrichmentSource
import org.opira.bookapi.maintenance.enrichment.EnrichmentStage
import org.opira.bookapi.maintenance.enrichment.QueueSource
import org.opira.bookapi.maintenance.enrichment.RateLimitBreaker
import org.opira.bookapi.maintenance.enrichment.RequestPacer
import org.opira.bookapi.maintenance.enrichment.parseEnrichmentArgs
import org.opira.bookapi.maintenance.enrichment.watchedBy

private const val INTERVAL_MS = 60L
private const val REQUESTS = 4
private const val TOO_MANY_REQUESTS = 429
private const val SERVER_ERROR = 500
private const val LIMIT = 25
private const val BUDGET = 400
private const val SAMPLE_EVERY = 100
private const val SAMPLE_EVERY_BIG = 1000
private const val POPULATION = 20_000
private const val HEX_RADIX = 16
private const val HEX_DIGITS = 4
private val QUERY = LookupQuery(sourceId = "id", isbn = null, title = null, firstAuthor = null)

private fun parsed(vararg args: String) = parseEnrichmentArgs(arrayOf(*args))

class EnrichmentToolTest : BehaviorSpec({

    Given("a pacer that allows one request every 60 ms") {
        val pacer = RequestPacer(INTERVAL_MS.milliseconds)

        When("four requests are made one after the other") {
            val start = TimeSource.Monotonic.markNow()
            repeat(REQUESTS) { pacer.await() }
            val elapsed = start.elapsedNow()

            Then("the last one waited for the three intervals before it") {
                elapsed.inWholeMilliseconds shouldBeGreaterThanOrEqualTo (REQUESTS - 1) * INTERVAL_MS
            }
        }

    }

    Given("a filter that takes one record in 100") {
        val filter = EnrichmentFilter(every = SAMPLE_EVERY)
        // Failure ids as MongoDB makes them: a fixed prefix and a counter that grows by one.
        val ids = (0 until POPULATION).map { "6730a1b2c3d4e5f6a7b8" + it.toString(HEX_RADIX).padStart(HEX_DIGITS, '0') }

        When("it is applied to a long run of consecutive ids") {
            val taken = ids.count(filter::takes)

            Then("about one in 100 is taken, whatever order the ids come in, and the same ones every time") {
                taken shouldBeInRange (POPULATION / SAMPLE_EVERY * 7 / 10)..(POPULATION / SAMPLE_EVERY * 13 / 10)
                ids.filter(filter::takes) shouldBe ids.reversed().filter(filter::takes).reversed()
            }

            Then("without a value, or with 1, every record is taken") {
                ids.all(EnrichmentFilter()::takes) shouldBe true
                ids.all(EnrichmentFilter(every = 1)::takes) shouldBe true
            }
        }
    }

    Given("a lookup watched by a rate limit breaker") {
        val breaker = RateLimitBreaker()

        When("the source answers 429") {
            val watched = BookMetadataLookup { throw LookupHttpException(TOO_MANY_REQUESTS) }.watchedBy("Test source", breaker)
            // The answer still reaches the caller.
            shouldThrow<LookupHttpException> { watched(QUERY) }

            Then("the answer still reaches the caller, and the breaker remembers which source it was, once") {
                breaker.takeTrip() shouldBe "Test source"
                breaker.takeTrip().shouldBeNull()
            }
        }

        When("the source answers another error") {
            val watched = BookMetadataLookup { throw LookupHttpException(SERVER_ERROR) }.watchedBy("Test source", breaker)
            shouldThrow<LookupHttpException> { watched(QUERY) }

            Then("the breaker is not tripped") {
                breaker.takeTrip().shouldBeNull()
            }
        }
    }

    Given("command lines") {
        When("a full dry-run line is given") {
            val result = parsed("--missing=description,cover", "--present=isbn", "--source=api", "--limit=$LIMIT", "--daily-budget=$BUDGET")

            Then("it asks for a dry run of that queue, with the catalog as the only source") {
                val command = (result as Either.Right).value.shouldBeInstanceOf<EnrichmentCommand.Enrich>()
                command.options.apply shouldBe false
                command.options.filter.missing shouldBe setOf(MissingField.DESCRIPTION, MissingField.COVER)
                command.options.filter.present shouldBe setOf(MissingField.ISBN)
                command.options.filter.source shouldBe QueueSource.API
                command.options.limit shouldBe LIMIT
                command.options.budget shouldBe BUDGET
                command.options.sources shouldBe setOf(EnrichmentSource.CATALOG)
            }
        }

        When("--stage=ai is given without a queue") {
            val result = parsed("--stage=ai", "--limit=20")

            Then("the queue defaults to records whose description is the only gap") {
                val command = (result as Either.Right).value.shouldBeInstanceOf<EnrichmentCommand.Enrich>()
                command.options.stage shouldBe EnrichmentStage.AI
                command.options.filter.missing shouldBe setOf(MissingField.DESCRIPTION)
                command.options.filter.present shouldBe
                    setOf(MissingField.TITLE, MissingField.AUTHORS, MissingField.COVER, MissingField.ISBN)
                command.options.apply shouldBe false
            }
        }

        When("--stage=ai is given with its own queue") {
            val result = parsed("--stage=ai", "--missing=description,cover")

            Then("the queue the command line gives is kept") {
                val command = (result as Either.Right).value.shouldBeInstanceOf<EnrichmentCommand.Enrich>()
                command.options.filter.missing shouldBe setOf(MissingField.DESCRIPTION, MissingField.COVER)
                command.options.filter.present shouldBe emptySet()
            }
        }

        When("the stage is unknown, or catalogs are named for the AI stage") {
            val unknown = parsed("--stage=magic")
            val sourcesForAi = parsed("--stage=ai", "--sources=openlibrary")

            Then("each is an error") {
                (unknown as Either.Left).value shouldContain "magic"
                (sourcesForAi as Either.Left).value shouldContain "--sources"
            }
        }

        When("--every is given") {
            val result = parsed("--every=1000")

            Then("the queue is sampled") {
                val command = (result as Either.Right).value.shouldBeInstanceOf<EnrichmentCommand.Enrich>()
                command.options.filter.every shouldBe SAMPLE_EVERY_BIG
            }
        }

        When("--apply and --resume are given") {
            val result = parsed("--apply", "--resume=run-1", "--sources=catalog,openlibrary")

            Then("the run is applied, continued, and asks both catalogs") {
                val command = (result as Either.Right).value.shouldBeInstanceOf<EnrichmentCommand.Enrich>()
                command.options.apply shouldBe true
                command.options.resumeRunId shouldBe "run-1"
                command.options.sources shouldBe setOf(EnrichmentSource.CATALOG, EnrichmentSource.OPEN_LIBRARY)
            }
        }

        When("--undo is given") {
            val result = parsed("--undo=run-1")

            Then("it is an undo, whatever else is there") {
                (result as Either.Right).value shouldBe EnrichmentCommand.Undo("books-db", "run-1")
            }
        }

        When("an option is misspelled, a value is unknown, or a number is not positive") {
            val unknownOption = parsed("--mising=description")
            val unknownField = parsed("--missing=price")
            val unknownSource = parsed("--sources=google")
            val badNumber = parsed("--limit=0")
            val noValue = parsed("--limit")

            Then("each is an error that names the problem, never ignored") {
                (unknownOption as Either.Left).value shouldContain "--mising"
                (unknownField as Either.Left).value shouldContain "price"
                (unknownSource as Either.Left).value shouldContain "google"
                (badNumber as Either.Left).value shouldContain "--limit"
                (noValue as Either.Left).value shouldContain "--limit"
            }
        }
    }
})
