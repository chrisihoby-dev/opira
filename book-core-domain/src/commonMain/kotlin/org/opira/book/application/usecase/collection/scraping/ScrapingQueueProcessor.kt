package org.opira.book.application.usecase.collection.scraping

import arrow.core.raise.catch
import arrow.fx.coroutines.parMap
import co.touchlab.kermit.Logger
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.opira.book.application.ports.outbound.collection.observer.SessionCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingBatchPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingQueuePorts
import org.opira.book.application.ports.outbound.collection.scraping.UrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionEndUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusCasUpdater
import org.opira.book.application.ports.outbound.collection.session.ItemStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.ProcessingItemsReverter
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRenewer
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.session.stillOwnsSession
import org.opira.book.application.usecase.utils.notStoredPauseReason
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTING
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PARTIALLY_COMPLETED
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING
import org.opira.book.domain.model.book.scraped.RouteInfos.BookInfosRoute
import org.opira.book.domain.model.book.scraped.RouteInfos.UrlInfosRoute
import org.opira.book.domain.model.book.scraped.toPauseMessage

private val logger = Logger.withTag("ScrapingQueueProcessor")
private const val CHUNK_SIZE = 10
private const val JITTER_MIN_FACTOR = 0.85
private const val JITTER_RANGE = 0.3
private const val EMPTY_QUEUE_RETRY_DELAY_MS = 1000L

private val ACTIVE_STATUSES = setOf(
    IN_PROGRESS,
    HARVESTING,
    HARVESTED
)

/**
 * Executes the main queue processing loop for a web scraping collection session.
 *
 * Repeatedly claims pending URL batches from the queue, executes scraping and persistence,
 * and handles fatal error transitions by pausing the session safely.
 *
 * @param sessionId The identifier of the collection session.
 * @param workerId The worker that holds the lease of the session; the loop stops once it no longer does.
 */
context(
    ports: ScrapingQueuePorts,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer
)
suspend fun processScrapingQueue(sessionId: String, workerId: String) {
    logger.i { "Starting queue processing for session $sessionId" }

    while (true) {
        val shouldContinue = catch({
            processNextBatch(sessionId, workerId)
        }) { error ->
            logger.e(error) { "Fatal error processing session $sessionId." }
            pauseAndStop(sessionId, "Fatal error: ${error.message ?: error::class.simpleName}")
        }

        if (!shouldContinue) break
    }
    logger.i { "Queue processing loop finished for session $sessionId" }
}

/**
 * Claims and processes the next batch of [ScrapeUrl] items from the queue.
 *
 * @return `true` if processing should continue; `false` if the queue is drained or session is inactive.
 */
context(
    ports: ScrapingQueuePorts,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer
)
private suspend fun processNextBatch(sessionId: String, workerId: String): Boolean {
    val session = ports.getSession(sessionId)
    if (session !is WebScrape || session.status !in ACTIVE_STATUSES) {
        logger.i { "Stopping queue processing for session $sessionId because status is ${session?.status}" }
        return false
    }
    if (!stillOwnsSession(sessionId, workerId)) {
        logger.w { "Worker $workerId lost session $sessionId. Leaving its queue to the worker that has it now." }
        return false
    }

    val pending = ports.claimPendingItems(sessionId, CHUNK_SIZE).filterIsInstance<ScrapeUrl>()
    return if (pending.isEmpty()) {
        handleEmptyQueue(session)
    } else {
        handleBatchScraping(session, pending, workerId)
    }
}

/**
 * Handles queue-empty conditions by either waiting for in-progress harvesting or marking session completed.
 */
context(
    sessions: CollectionSessionProvider,
    status: CollectionSessionStatusCasUpdater,
    end: CollectionSessionEndUpdater,
    observer: SessionCompletedObserver
)
private suspend fun handleEmptyQueue(session: WebScrape): Boolean {
    if (session.status == HARVESTING) {
        logger.i { "Queue is empty but harvesting is still in progress for session ${session.id}. Waiting..." }
        delay(EMPTY_QUEUE_RETRY_DELAY_MS.milliseconds)
        return true
    } else {
        logger.i { "No more pending URLs for session ${session.id}. Marking completed." }
        val finalSession = sessions.getSession(session.id)
        val finalStatus = if (finalSession?.isHarvestingComplete == false || finalSession?.harvestError != null) {
            PARTIALLY_COMPLETED
        } else {
            COMPLETED
        }
        // Atomic: a pause (or a failure) since the loop read the session must not be overwritten.
        val completed = status.compareAndSetStatus(session.id, expected = session.status, newStatus = finalStatus)
        if (completed) {
            end.updateSessionEnd(session.id, now())
            observer.onSessionCompleted(session.id)
        } else {
            logger.i { "Queue of session ${session.id} is empty, but the session left ${session.status}. Not completing it." }
        }
        return false
    }
}

/**
 * Processes a batch of pending URLs and handles batch-level errors / auto-pausing.
 */
context(
    ports: ScrapingBatchPorts,
    status: CollectionSessionStatusCasUpdater,
    queue: ProcessingItemsReverter,
    leases: SessionLeaseRenewer,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer
)
private suspend fun handleBatchScraping(session: WebScrape, pending: List<ScrapeUrl>, workerId: String): Boolean {
    // Atomic: if the session was paused (or failed) since the loop read it, keep that status, hand the batch back and stop.
    if (session.status == HARVESTED &&
        !status.compareAndSetStatus(session.id, expected = HARVESTED, newStatus = IN_PROGRESS)
    ) {
        logger.i { "Session ${session.id} left HARVESTED before its batch started. Handing the batch back." }
        pending.forEach { ports.updateItemStatus(it.id, PENDING, null) }
        return false
    }

    logger.i { "Processing batch of ${pending.size} URLs for session ${session.id}" }

    return try {
        catch({ executeScrapingAndIntegration(session, pending) }) { error ->
            val pauseMessage = error.toPauseMessage("Fatal error during scraping batch")
            logger.e(error) { "Fatal error processing batch in session ${session.id}. Resetting batch. Reason: $pauseMessage" }
            pending.forEach { ports.updateItemStatus(it.id, PENDING, null) }
            pauseAndStop(session.id, pauseMessage)
        }
    } catch (cancelled: CancellationException) {
        // Paused or shut down mid-batch: hand back every item not yet stored, scraped or not, so a resume does not
        // skip it. Not after losing the session: the items in flight are then those of the worker that took it over, and that
        // worker already returned this batch.
        withContext(NonCancellable) {
            if (stillOwnsSession(session.id, workerId)) {
                queue.revertProcessingItems(session.id)
            }
        }
        throw cancelled
    }
}

/**
 * The engine's own pause (a fatal error, or external errors in a batch), in one atomic step: the session is paused with
 * [reason] only if it is still pausable, so a status set elsewhere (finished, failed, paused by someone else) is never
 * overwritten, not even one set a moment ago. The observer hears of the pause only if it happened.
 *
 * Either way the loop stops: the caller has already returned the batch's URLs to the queue for a resume.
 *
 * @return always `false`, so the loop stops.
 */
context(
    pauser: CollectionSessionPauseCasUpdater,
    observer: SessionPausedObserver
)
internal suspend fun pauseAndStop(sessionId: String, reason: String): Boolean {
    if (pauser.compareAndPause(sessionId, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = reason)) {
        observer.onSessionPaused(sessionId)
    } else {
        logger.w { "Session $sessionId is gone or no longer pausable; not pausing. Reason: $reason" }
    }
    return false
}

/**
 * Executes parallel HTML fetching, parsing, and storing for a batch of URLs.
 */
context(
    ports: ScrapingBatchPorts,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer
)
private suspend fun executeScrapingAndIntegration(
    session: WebScrape,
    pending: List<ScrapeUrl>
): Boolean {
    val startTime = now()
    logger.i { "Starting scraping of batch of ${pending.size} URLs for session ${session.id} with concurrency ${session.concurrency} and delay ${session.delayMs}ms" }

    // One outcome per queued URL, in the order of [pending].
    val scrapedResults = convertUrls { converter ->
        pending.parMap(concurrency = session.concurrency) { queuedUrl ->
            scrapeSingleUrl(queuedUrl, converter, session.delayMs, session.initiatedBy)
        }
    }

    val report = when (val outcome = storeBooks(scrapedResults)) {
        is StoreOutcome.Stored -> outcome.report
        is StoreOutcome.NotStored -> {
            // Nothing was saved, the refused and failed URLs neither: the whole batch is collected again on a resume, and
            // counted then.
            logger.w { "Session ${session.id}: batch of ${pending.size} URLs not stored (${outcome.reason}). Returning it to PENDING." }
            pending.forEach { ports.updateItemStatus(it.id, PENDING, null) }
            return pauseAndStop(session.id, notStoredPauseReason(scrapedResults.count { it is CollectedBook }, outcome.reason))
        }
    }

    // A book is done only once stored. Until this line it stays PROCESSING, so a stop or a crash mid-batch hands it
    // back to the queue instead of losing it; a crash right after the store collects it again, which the storer
    // accepts.
    pending.zip(scrapedResults).forEach { (queuedUrl, result) ->
        if (result is CollectedBook) {
            ports.updateItemStatus(queuedUrl.id, QueuedItemStatus.COMPLETED, null)
        }
    }

    ports.incrementSessionCounts(
        sessionId = session.id,
        scrapedDelta = scrapedResults.size,
        successDelta = report.bookProcessSuccessCount,
        failureDelta = report.bookProcessFailureCount,
        externalErrorsDelta = report.externalErrorsCount
    )

    val duration = now() - startTime
    val successfulScrapes = scrapedResults.count { it is CollectedBook }
    logger.i {
        "Completed batch of ${scrapedResults.size} of ${pending.size} URLs for session ${session.id} in ${duration.inWholeMilliseconds}ms. " +
        "Scraped successfully: $successfulScrapes, Stored success: ${report.bookProcessSuccessCount}, " +
        "Stored failure: ${report.bookProcessFailureCount}, External errors: ${report.externalErrorsCount}"
    }
    ports.onBatchScraped(session.id, report.bookProcessSuccessCount, report.bookProcessFailureCount, report.externalErrorsCount)

    if (report.externalErrorsCount == 0) return true

    // Refused and failed URLs go back to the queue, so a resume retries them.
    pending.zip(scrapedResults).forEach { (queuedUrl, result) ->
        if (result !is CollectedBook) {
            ports.updateItemStatus(queuedUrl.id, PENDING, null)
        }
    }

    val pauseReason = "Encountered ${report.externalErrorsCount} external errors (e.g. a page the source refused)."
    logger.w { "Session ${session.id} hit ${report.externalErrorsCount} external errors. Failed URLs were returned to PENDING. Pausing." }
    return pauseAndStop(session.id, pauseReason)
}

/**
 * Scrapes an individual URL with humanized delay jitter and error classification.
 */
context(items: ItemStatusUpdater)
private suspend fun scrapeSingleUrl(
    queuedUrl: ScrapeUrl,
    converter: UrlToScrapedItemConverter,
    delayMs: Long,
    initiatedBy: String
): CollectedBookInfos {
    if (delayMs > 0) {
        // Add ±15% jitter to humanize the request delays
        val jitter = JITTER_MIN_FACTOR + Random.nextDouble() * JITTER_RANGE
        val randomizedDelayMs = (delayMs * jitter).toLong()
        delay(randomizedDelayMs.milliseconds)
    }

    val route = queuedUrl.ean?.let { ean ->
        BookInfosRoute(ean, queuedUrl.url)
    } ?: UrlInfosRoute(queuedUrl.url)

    val result = catch({ converter(route) }) { err ->
        // `catch` lets a cancellation (pause / shutdown) through, so it is never recorded as a failed URL.
        BookPageError(err.message ?: "Unknown error", queuedUrl.url)
    }

    val mappedResult = when (result) {
        is CollectedBook -> {
            val updatedBookInfo = when (val bi = result.bookInfo) {
                is ScrapedBookInfo -> bi.copy(collectedBy = initiatedBy)
                is ApiBookInfo -> bi.copy(collectedBy = initiatedBy)
            }
            result.copy(bookInfo = updatedBookInfo)
        }
        else -> result
    }

    when (mappedResult) {
        // Stays PROCESSING: marked COMPLETED once the batch is stored (executeScrapingAndIntegration).
        is CollectedBook -> Unit
        is AccessRefusedError -> {
            val errorMsg = mappedResult.error
            logger.e { "Access refused: $errorMsg" }
            items.updateItemStatus(queuedUrl.id, QueuedItemStatus.FAILED, errorMsg)
        }
        is BookPageError -> {
            items.updateItemStatus(queuedUrl.id, QueuedItemStatus.FAILED, mappedResult.error)
        }
        is CollectionProcessError -> {
            items.updateItemStatus(queuedUrl.id, QueuedItemStatus.FAILED, mappedResult.error)
        }
    }
    return mappedResult
}








