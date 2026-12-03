package org.opira.book.application.usecase.collection.api

import arrow.fx.coroutines.parMap
import co.touchlab.kermit.Logger
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTING
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.canPause

private val logger = Logger.withTag("ApiIntegrationQueueProcessor")

private const val JITTER_MIN_FACTOR = 0.85
private const val JITTER_RANGE = 0.3
private const val MIN_CONCURRENCY = 1

private val ACTIVE_STATUSES = setOf(
    IN_PROGRESS,
    HARVESTING,
    HARVESTED
)

/**
 * Executes the queue processing loop for an API integration collection session.
 *
 * Continuously polls and processes batches of queued API pages until no pending pages remain
 * or the session is paused / completed.
 *
 * @param sessionId The identifier of the collection session to process.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun processApiIntegrationQueue(sessionId: String) {
    logger.i { "Starting API queue processing for session $sessionId" }

    while (true) {
        val shouldContinue = runCatching {
            processNextApiBatch(sessionId)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            logger.e(error) { "Queue processor unhandled error for session $sessionId. Pausing." }
            pauseIfStillPausable(sessionId, "Queue processor crashed: ${error.message}")
        }.getOrDefault(false)

        if (!shouldContinue) break
    }
    logger.i { "API queue processing loop finished for session $sessionId" }
}

/**
 * Claims and executes the next batch of queued API pages according to session concurrency.
 * @return true if processing should continue for subsequent batches; false if finished or paused.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun processNextApiBatch(sessionId: String): Boolean {
    val session = statePorts.sessionRepository.getSession(sessionId)
    if (session !is ApiCollection || session.status !in ACTIVE_STATUSES) {
        logger.i { "Stopping API queue processing for session $sessionId because status is ${session?.status}" }
        return false
    }

    val concurrency = session.concurrency.coerceAtLeast(MIN_CONCURRENCY)
    val pending = statePorts.queueRepository.claimPendingItems(sessionId, concurrency).filterIsInstance<ApiPage>()

    return if (pending.isEmpty()) {
        logger.i { "No more pending pages for session $sessionId. Marking completed." }
        // Atomic: a pause (or a failure) since the loop read the session must not be overwritten.
        if (statePorts.sessionRepository.compareAndSetStatus(sessionId, expected = session.status, newStatus = COMPLETED)) {
            statePorts.sessionRepository.updateSessionEnd(sessionId, now())
            engineObserver.onSessionCompleted(sessionId)
        } else {
            logger.i { "Queue of session $sessionId is empty, but the session left ${session.status}. Not completing it." }
        }
        false
    } else {
        logger.i { "Processing batch of ${pending.size} API pages for session $sessionId" }

        val result = runCatching {
            executeApiBatchIntegration(session, pending)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            logger.e(error) { "Fatal error processing batch in session $sessionId. Resetting batch and pausing." }
            pending.forEach { statePorts.queueRepository.updateItemStatus(it.id, QueuedItemStatus.PENDING, null) }
            pauseIfStillPausable(sessionId, "Fatal error during API batch: ${error.message ?: error::class.simpleName}")
        }

        result.getOrDefault(false)
    }
}

/**
 * The engine's own pause (a crash, a fatal batch error, pages that could not be fetched), applied only while the session
 * can still be paused: a session finished, failed or paused by someone else keeps its status and reason. The scrape
 * engine applies the same rule (`pauseAfterFatalError`).
 */
context(
    statePorts: ApiIntegrationStatePorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun pauseIfStillPausable(sessionId: String, reason: String) {
    val current = statePorts.sessionRepository.getSession(sessionId)
    if (current == null || !current.canPause) {
        logger.w { "Session $sessionId is ${current?.status ?: "gone"}; not pausing. Reason: $reason" }
    } else {
        statePorts.sessionRepository.updateSessionStatus(sessionId, PAUSED, reason)
        engineObserver.onSessionPaused(sessionId)
    }
}

/**
 * Concurrently fetches books across a batch of pages, queues forward pages (sliding window),
 * and persists the collected books.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun executeApiBatchIntegration(
    session: ApiCollection,
    pending: List<ApiPage>
): Boolean {
    val startTime = now()
    val concurrency = session.concurrency.coerceAtLeast(MIN_CONCURRENCY)

    val batchResults = pending.parMap(concurrency = concurrency) { queuedPage ->
        fetchSinglePage(session, queuedPage)
    }

    val allBooks = mutableListOf<CollectedBook>()
    val fatalErrorMessages = mutableListOf<String>()
    val nextPagesToQueue = mutableListOf<ApiPage>()

    batchResults.forEachIndexed { index, fetchResult ->
        val queuedPage = pending[index]

        when (fetchResult) {
            is ApiFetchResult.Success -> {
                val mappedBooks = fetchResult.books.map { cb ->
                    val updatedBookInfo = when (val bi = cb.bookInfo) {
                        is ScrapedBookInfo -> bi.copy(collectedBy = session.initiatedBy)
                        is ApiBookInfo -> bi.copy(collectedBy = session.initiatedBy)
                    }
                    cb.copy(bookInfo = updatedBookInfo)
                }
                allBooks.addAll(mappedBooks)
                statePorts.queueRepository.updateItemStatus(queuedPage.id, QueuedItemStatus.COMPLETED, null)

                if (fetchResult.books.isNotEmpty() && !fetchResult.isLastPage) {
                    val pageIndex = queuedPage.page
                    val nextPageIndex = pageIndex + concurrency
                    nextPagesToQueue.add(
                        ApiPage(
                            id = "${session.id}_page_$nextPageIndex",
                            sessionId = session.id,
                            page = nextPageIndex,
                            status = QueuedItemStatus.PENDING,
                            errorMessage = null
                        )
                    )
                }
            }
            is ApiFetchResult.PageError -> {
                logger.w { "Session ${session.id} integration API encountered page error: ${fetchResult.message}" }
                statePorts.queueRepository.updateItemStatus(queuedPage.id, QueuedItemStatus.FAILED, fetchResult.message)
            }
            is ApiFetchResult.FatalError -> {
                logger.e { "Session ${session.id} integration API encountered fatal error: ${fetchResult.message}" }
                statePorts.queueRepository.updateItemStatus(queuedPage.id, QueuedItemStatus.PENDING, fetchResult.message)
                fatalErrorMessages += fetchResult.message
            }
        }
    }
    val totalExternalErrors = fatalErrorMessages.size

    if (nextPagesToQueue.isNotEmpty()) {
        statePorts.queueRepository.insertQueuedItems(nextPagesToQueue)
    }

    val report = if (allBooks.isNotEmpty()) {
        executionPorts.storer(allBooks)
    } else {
        ProcessReportModel()
    }

    statePorts.sessionRepository.incrementSessionCounts(
        sessionId = session.id,
        harvestedDelta = allBooks.size,
        scrapedDelta = allBooks.size,
        successDelta = report.bookProcessSuccessCount,
        failureDelta = report.bookProcessFailureCount,
        externalErrorsDelta = totalExternalErrors + report.externalErrorsCount
    )

    val duration = now() - startTime
    logger.i {
        "Completed batch of ${pending.size} pages for session ${session.id} in ${duration.inWholeMilliseconds}ms. " +
        "Success books fetched: ${allBooks.size}, " +
        "Stored success: ${report.bookProcessSuccessCount}, " +
        "Stored failure: ${report.bookProcessFailureCount}"
    }

    engineObserver.onBatchScraped(session.id, report.bookProcessSuccessCount, report.bookProcessFailureCount, totalExternalErrors + report.externalErrorsCount)

    if (totalExternalErrors > 0) {
        val pauseReason = apiPauseReason(fatalErrorMessages)
        logger.w(pauseReason)
        pauseIfStillPausable(session.id, pauseReason)
        return false
    }

    return true
}

/**
 * The pause reason shown to the user when pages of a batch could not be fetched: how many, and why, in the source's own
 * words (each distinct message once), so a timeout is not mistaken for a rate limit.
 */
internal fun apiPauseReason(fatalErrorMessages: List<String>): String {
    val count = fatalErrorMessages.size
    val pages = if (count == 1) "1 page" else "$count pages"
    val causes = fatalErrorMessages.map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }.distinct()
    val because = if (causes.isEmpty()) "" else ": ${causes.joinToString("; ")}"
    return "$pages could not be fetched$because. Resume the session to retry them."
}

/**
 * Fetches a single API page with randomized rate-limiting jitter.
 */
context(executionPorts: ApiIntegrationExecutionPorts)
private suspend fun fetchSinglePage(
    session: ApiCollection,
    queuedPage: ApiPage
): ApiFetchResult {
    val delayMs = session.delayMs
    if (delayMs > 0) {
        val jitter = JITTER_MIN_FACTOR + Random.nextDouble() * JITTER_RANGE
        val randomizedDelayMs = (delayMs * jitter).toLong()
        delay(randomizedDelayMs.milliseconds)
    }

    val pageIndex = queuedPage.page

    return runCatching {
        val query = when (session) {
            is ApiCollection.LabelValueIndexedQuery -> {
                ApiFetchQuery.LabelValueIndexedQuery(
                    dataSource = session.dataSource,
                    searchLabel = session.searchLabel,
                    searchValue = session.searchValue,
                    pageIndex = pageIndex
                )
            }
            is ApiCollection.SimpleIndexedQuery -> {
                ApiFetchQuery.SimpleIndexedQuery(
                    dataSource = session.dataSource,
                    query = session.query,
                    pageIndex = pageIndex
                )
            }
        }
        executionPorts.fetcher(query)
    }.getOrElse { err ->
        if (err is CancellationException) throw err
        ApiFetchResult.FatalError.GenericError(err.message ?: "Unknown API network error")
    }
}


