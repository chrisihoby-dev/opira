package org.opira.book.application.usecase.collection.scraping

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.FAILED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTING
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING
import org.opira.book.domain.model.book.scraped.RouteInfos.BookInfosRoute

private val logger = Logger.withTag("ScrapingHarvester")

/**
 * Executes the catalog harvesting stage for a web scraping collection session.
 *
 * Traverses catalog / search result pages via SearchCatalogHarvester, converts route items
 * to pending [ScrapeUrl] entities, and enqueues them into CollectionQueueRepository while updating
 * session harvest metrics.
 *
 * @param session The active web scraping session.
 * @param parentJob Coroutine job to cancel cooperatively if an unrecoverable cancellation occurs.
 */
context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
internal suspend fun executeHarvesting(session: WebScrape, parentJob: Job?) {
    if (session.isHarvestingComplete) {
        logger.i { "Harvesting already marked as complete for session ${session.id}, skipping harvester." }
        return
    }

    val failure = try {
        catch({
            executionPorts.catalogHarvester(session) { routeInfos ->
                val currentSession = statePorts.sessionRepository.getSession(session.id)
                if (currentSession?.status == FAILED) {
                    error("Session was failed.")
                }

                val queuedUrls = routeInfos.map { info ->
                    ScrapeUrl(
                        id = "${session.id}_${info.url.hashCode()}",
                        sessionId = session.id,
                        url = info.url,
                        ean = if (info is BookInfosRoute) info.ean else null,
                        status = PENDING,
                        errorMessage = null
                    )
                }
                statePorts.queueRepository.insertQueuedItems(queuedUrls)

                val currentBatchSize = queuedUrls.size
                statePorts.sessionRepository.incrementSessionCounts(
                    sessionId = session.id,
                    harvestedDelta = currentBatchSize
                )
            }

            val finalSession = statePorts.sessionRepository.getSession(session.id)
            val finalHarvested = finalSession?.totalHarvested ?: 0
            logger.i { "Completed harvesting for session ${session.id}. Total harvested: $finalHarvested" }
            engineObserver.onHarvestCompleted(session.id, finalHarvested)
            statePorts.sessionRepository.markHarvestingComplete(session.id)
            // Atomic: a pause (or a failure) can land at any moment since the read above, and must not be overwritten.
            val recorded = statePorts.sessionRepository.compareAndSetStatus(session.id, expected = HARVESTING, newStatus = HARVESTED)
            if (!recorded) {
                logger.i { "Harvesting finished, but session ${session.id} is no longer HARVESTING. Leaving its status unchanged." }
            }
            null
        }) { error -> error }
    } catch (cancelled: CancellationException) {
        parentJob?.cancel(cancelled)
        throw cancelled
    }
    if (failure != null) executionPorts.failureHandler.handleFailure(session.id, failure)
}








