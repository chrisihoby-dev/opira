package org.opira.scrapapi.scraper.adapters.outbound.shared

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeInstanceOf
import io.mockk.mockk
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.RouteInfos
import org.opira.book.domain.model.book.scraped.ScrapingException

private const val STALL_MS = 300L
private const val POLL_MS = 40L
private const val STEADY_BATCHES = 8
private const val STEADY_GAP_MS = 100L
private const val OUTER_TIMEOUT_MS = 150L
private val SESSION: WebScrape = mockk(relaxed = true)

private fun batch(n: Int) = listOf<RouteInfos>(RouteInfos.UrlInfosRoute("https://www.gutenberg.org/ebooks/$n"))

private fun guarded(delegate: SearchCatalogHarvester, stallMs: Long = STALL_MS) =
    StallGuardedCatalogHarvester(delegate, stallMs.milliseconds, pollInterval = POLL_MS.milliseconds)

class StallGuardedCatalogHarvesterTest : BehaviorSpec({

    Given("a harvest that delivers one batch and then hangs") {
        val received = mutableListOf<Int>()
        val hanging = SearchCatalogHarvester { _, onChunk ->
            onChunk(batch(1))
            awaitCancellation()
        }

        When("no further batch arrives within the stall timeout") {
            val failure = shouldThrow<ScrapingException.SourceUnavailableException> {
                guarded(hanging).invoke(SESSION) { received += it.size }
            }

            Then("it fails with a visible, non-cancellation error that names the stall") {
                failure.message shouldContain "Harvest stalled"
                failure.shouldNotBeInstanceOf<CancellationException>()
            }

            Then("the batch delivered before the stall is kept") {
                received shouldBe listOf(1)
            }
        }
    }

    Given("a harvest that never produces anything") {
        When("it exceeds the stall timeout") {
            val neverProgressing = SearchCatalogHarvester { _, _ -> awaitCancellation() }

            Then("it is failed too, not just a harvest that stalls midway") {
                shouldThrow<ScrapingException.SourceUnavailableException> {
                    guarded(neverProgressing).invoke(SESSION) { }
                }
            }
        }
    }

    Given("a large harvest that keeps producing batches for longer than the stall timeout") {
        val received = mutableListOf<Int>()
        val steady = SearchCatalogHarvester { _, onChunk ->
            repeat(STEADY_BATCHES) { index ->
                delay(STEADY_GAP_MS)
                onChunk(batch(index))
            }
        }

        When("every gap is shorter than the timeout although the total is much longer") {
            guarded(steady).invoke(SESSION) { received += it.size }

            Then("it completes without error: the deadline limits inactivity, not total duration") {
                received.size shouldBe STEADY_BATCHES
            }
        }
    }

    Given("a harvest that finishes normally") {
        val received = mutableListOf<RouteInfos>()
        val quick = SearchCatalogHarvester { _, onChunk ->
            onChunk(batch(1))
            onChunk(batch(2))
        }

        When("it is run through the guard") {
            guarded(quick).invoke(SESSION) { received += it }

            Then("all batches pass through in order and nothing is raised") {
                received.map { (it as RouteInfos.UrlInfosRoute).url.substringAfterLast('/') } shouldBe listOf("1", "2")
            }
        }
    }

    Given("a harvest that fails by itself") {
        val failing = SearchCatalogHarvester { _, _ -> throw ScrapingException.AccessRefusedException("blocked") }

        When("the delegate throws before any stall") {
            val failure = shouldThrow<ScrapingException.AccessRefusedException> { guarded(failing).invoke(SESSION) { } }

            Then("its own error propagates unchanged and is not rewritten as a stall") {
                failure.message shouldBe "blocked"
            }
        }
    }

    Given("a caller that cancels while the harvest is hanging") {
        val hanging = SearchCatalogHarvester { _, _ -> awaitCancellation() }

        When("the surrounding scope times out well before the stall deadline") {
            val failure = shouldThrow<CancellationException> {
                withTimeout(OUTER_TIMEOUT_MS) { guarded(hanging, stallMs = 60_000L).invoke(SESSION) { } }
            }

            Then("the cancellation propagates as a cancellation, never converted into a stall failure") {
                failure.shouldNotBeInstanceOf<ScrapingException>()
            }
        }
    }

    Given("the withStallGuard factory") {
        val delegate = SearchCatalogHarvester { _, _ -> }

        When("no deadline is configured (the Host baseline)") {
            Then("the harvester is returned untouched") {
                delegate.withStallGuard(null) shouldBeSameInstanceAs delegate
            }
        }

        When("a deadline is configured (the Container profile)") {
            Then("the harvester is wrapped in the stall guard") {
                delegate.withStallGuard(STALL_MS).shouldBeInstanceOf<StallGuardedCatalogHarvester>()
            }
        }

        When("a non-positive deadline is supplied") {
            Then("it is rejected instead of failing every harvest immediately") {
                shouldThrow<IllegalArgumentException> { StallGuardedCatalogHarvester(delegate, 0.milliseconds) }
            }
        }
    }
})
