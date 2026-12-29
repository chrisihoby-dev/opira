package org.opira.book.application.usecase.collection.scraping

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingPorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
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
 * Traverses catalog / search result pages via [SearchCatalogHarvester], converts route items
 * to pending [ScrapeUrl] entities, and adds them to the queue while updating session harvest metrics.
 *
 * @param session The active web scraping session.
 * @param parentJob Coroutine job to cancel cooperatively if an unrecoverable cancellation occurs.
 */
context(
    ports: HarvestingPorts,
    harvestCatalog: SearchCatalogHarvester
)
internal suspend fun executeHarvesting(session: WebScrape, parentJob: Job?) {
    if (session.isHarvestingComplete) {
        logger.i { "Harvesting already marked as complete for session ${session.id}, skipping harvester." }
        return
    }

    val failure = try {
        catch({
            harvestCatalog(session) { routeInfos ->
                val currentSession = ports.getSession(session.id)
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
                ports.insertQueuedItems(queuedUrls)

                val currentBatchSize = queuedUrls.size
                ports.incrementSessionCounts(
                    sessionId = session.id,
                    harvestedDelta = currentBatchSize
                )
            }

            val finalSession = ports.getSession(session.id)
            val finalHarvested = finalSession?.totalHarvested ?: 0
            logger.i { "Completed harvesting for session ${session.id}. Total harvested: $finalHarvested" }
            ports.onHarvestCompleted(session.id, finalHarvested)
            ports.markHarvestingComplete(session.id)
            // Atomic: a pause (or a failure) can land at any moment since the read above, and must not be overwritten.
            val recorded = ports.compareAndSetStatus(session.id, expected = HARVESTING, newStatus = HARVESTED)
            if (!recorded) {
                logger.i { "Harvesting finished, but session ${session.id} is no longer HARVESTING. Leaving its status unchanged." }
            }
            null
        }) { error -> error }
    } catch (cancelled: CancellationException) {
        parentJob?.cancel(cancelled)
        throw cancelled
    }
    if (failure != null) ports.handleFailure(session.id, failure)
}








