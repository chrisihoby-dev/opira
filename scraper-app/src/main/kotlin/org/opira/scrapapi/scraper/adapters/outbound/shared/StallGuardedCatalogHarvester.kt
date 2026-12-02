package org.opira.scrapapi.scraper.adapters.outbound.shared

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.book.application.ports.outbound.collection.scraping.BookUrlHandler
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.ScrapingException

private val DEFAULT_POLL_INTERVAL = 1.seconds
private const val NANOS_PER_MILLI = 1_000_000L

/**
 * Decorates a [SearchCatalogHarvester] with a **stall deadline**: if the harvest makes no progress (no batch of
 * URLs delivered) for [stallTimeout], it is cancelled and fails with a visible [ScrapingException.SourceUnavailableException]
 * instead of hanging for as long as the browser takes to give up (a stuck `Page.navigate` once held a session ~17 minutes).
 *
 * It limits *inactivity*, not total duration, so a large catalog that keeps producing batches is never cut off.
 * A genuine cancellation of the caller is propagated unchanged and is never mistaken for a stall.
 */
class StallGuardedCatalogHarvester(
    private val delegate: SearchCatalogHarvester,
    private val stallTimeout: Duration,
    private val pollInterval: Duration = DEFAULT_POLL_INTERVAL,
) : SearchCatalogHarvester {

    init {
        require(stallTimeout.isPositive()) { "stallTimeout must be positive, was $stallTimeout" }
    }

    override suspend fun invoke(session: WebScrape, onChunk: BookUrlHandler) {
        val lastProgressNanos = AtomicLong(System.nanoTime())
        val stalled = AtomicBoolean(false)
        try {
            coroutineScope {
                val work = async {
                    delegate(session) { chunk ->
                        lastProgressNanos.set(System.nanoTime())
                        onChunk(chunk)
                        lastProgressNanos.set(System.nanoTime())
                    }
                }
                val watchdog = launch {
                    while (isActive && work.isActive) {
                        delay(pollInterval)
                        val idleMs = (System.nanoTime() - lastProgressNanos.get()) / NANOS_PER_MILLI
                        if (work.isActive && idleMs.milliseconds > stallTimeout) {
                            stalled.set(true)
                            work.cancel(CancellationException("Harvest stalled for ${idleMs}ms"))
                        }
                    }
                }
                try {
                    work.await()
                } finally {
                    watchdog.cancel()
                }
            }
        } catch (cancelled: CancellationException) {
            if (stalled.get()) {
                throw ScrapingException.SourceUnavailableException(
                    "Harvest stalled: no progress for $stallTimeout. The browser may be hung; the session was failed instead of waiting.",
                    cancelled,
                )
            }
            throw cancelled
        }
    }
}

/**
 * Applies a [StallGuardedCatalogHarvester] when [stallTimeoutMs] is set, and returns the harvester untouched when it
 * is `null`, so a profile without a stall deadline (the Host baseline) behaves exactly as before.
 */
fun SearchCatalogHarvester.withStallGuard(stallTimeoutMs: Long?): SearchCatalogHarvester =
    if (stallTimeoutMs == null) this else StallGuardedCatalogHarvester(this, stallTimeoutMs.milliseconds)
