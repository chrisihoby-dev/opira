package org.opira.book.application.usecase.collection.api

import arrow.core.raise.catch
import arrow.fx.coroutines.parMap
import co.touchlab.kermit.Logger
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.session.stillOwnsSession
import org.opira.book.application.usecase.utils.notStoredPauseReason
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
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PARTIALLY_COMPLETED
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.QueuedItemStatus

private val logger = Logger.withTag("ApiIntegrationQueueProcessor")

private const val JITTER_MIN_FACTOR = 0.85
private const val JITTER_RANGE = 0.3
private const val MIN_CONCURRENCY = 1

/** After this many failed pages in a row the engine stops looking further: the source is most likely past its end. */
private const val MAX_FAILED_PAGES_IN_A_ROW = 3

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
 * @param workerId The worker that holds the lease of the session; the loop stops once it no longer does.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun processApiIntegrationQueue(sessionId: String, workerId: String) {
    logger.i { "Starting API queue processing for session $sessionId" }

    while (true) {
        val shouldContinue = catch({
            processNextApiBatch(sessionId, workerId)
        }) { error ->
            logger.e(error) { "Queue processor unhandled error for session $sessionId. Pausing." }
            pauseIfStillPausable(sessionId, "Queue processor crashed: ${error.message}")
            false
        }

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
private suspend fun processNextApiBatch(sessionId: String, workerId: String): Boolean {
    val session = statePorts.sessionRepository.getSession(sessionId)
    if (session !is ApiCollection || session.status !in ACTIVE_STATUSES) {
        logger.i { "Stopping API queue processing for session $sessionId because status is ${session?.status}" }
        return false
    }
    if (!stillOwnsSession(sessionId, workerId, leases = statePorts.leaseManager)) {
        logger.w { "Worker $workerId lost API session $sessionId. Leaving its queue to the worker that has it now." }
        return false
    }

    val concurrency = session.concurrency.coerceAtLeast(MIN_CONCURRENCY)
    val pending = statePorts.queueRepository.claimPendingItems(sessionId, concurrency).filterIsInstance<ApiPage>()

    return if (pending.isEmpty()) {
        completeSession(session)
        false
    } else {
        logger.i { "Processing batch of ${pending.size} API pages for session $sessionId" }

        catch({
            executeApiBatchIntegration(session, pending)
        }) { error ->
            logger.e(error) { "Fatal error processing batch in session $sessionId. Resetting batch and pausing." }
            pending.forEach { statePorts.queueRepository.updateItemStatus(it.id, QueuedItemStatus.PENDING, null) }
            pauseIfStillPausable(sessionId, "Fatal error during API batch: ${error.message ?: error::class.simpleName}")
            false
        }
    }
}

/**
 * Ends a session whose queue is empty: COMPLETED, or PARTIALLY_COMPLETED when some of its pages could not be read, with
 * the reason recorded first, so whoever sees the status also sees why.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun completeSession(session: ApiCollection) {
    val failedPages = statePorts.queueRepository.getQueuedItems(session.id)
        .filterIsInstance<ApiPage>()
        .filter { it.status == QueuedItemStatus.FAILED }
    val finalStatus = if (failedPages.isEmpty()) COMPLETED else PARTIALLY_COMPLETED
    if (failedPages.isNotEmpty()) {
        statePorts.sessionRepository.markHarvestingComplete(session.id, failedPagesReason(failedPages))
    }

    logger.i { "No more pending pages for session ${session.id}. Marking $finalStatus." }
    // Atomic: a pause (or a failure) since the loop read the session must not be overwritten.
    if (statePorts.sessionRepository.compareAndSetStatus(session.id, expected = session.status, newStatus = finalStatus)) {
        statePorts.sessionRepository.updateSessionEnd(session.id, now())
        engineObserver.onSessionCompleted(session.id)
    } else {
        logger.i { "Queue of session ${session.id} is empty, but the session left ${session.status}. Not completing it." }
    }
}

/**
 * The engine's own pause (a crash, a fatal batch error, pages that could not be fetched), in one atomic step: the session
 * is paused with [reason] only if it is still pausable, so a session finished, failed or paused by someone else keeps
 * its status and reason, even one set a moment ago. The scrape engine applies the same rule (`pauseAndStop`).
 */
context(
    statePorts: ApiIntegrationStatePorts,
    engineObserver: ApiIntegrationEngineObserver
)
internal suspend fun pauseIfStillPausable(sessionId: String, reason: String) {
    if (statePorts.sessionRepository.compareAndPause(sessionId, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = reason)) {
        engineObserver.onSessionPaused(sessionId)
    } else {
        logger.w { "Session $sessionId is gone or no longer pausable; not pausing. Reason: $reason" }
    }
}

/**
 * Concurrently fetches the books of a batch of pages, stores them, and only then queues the pages that follow and marks
 * the batch. A page is done only once its books are stored: a stop, a crash or a store that is unreachable before that
 * leaves it to be fetched again.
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
    val fetchedPages = pending.parMap(concurrency = session.concurrency.coerceAtLeast(MIN_CONCURRENCY)) { queuedPage ->
        FetchedPage(queuedPage, fetchSinglePage(session, queuedPage))
    }
    val books = fetchedPages.flatMap { it.collectedBooks(session.initiatedBy) }

    val report = when (val outcome = if (books.isEmpty()) StoreOutcome.Stored(ProcessReportModel()) else executionPorts.storer(books)) {
        is StoreOutcome.Stored -> outcome.report
        is StoreOutcome.NotStored -> {
            // Nothing was saved: the whole batch is fetched again on a resume, and counted then.
            logger.w { "Session ${session.id}: batch of ${pending.size} pages not stored (${outcome.reason}). Returning it to PENDING." }
            pending.forEach { statePorts.queueRepository.updateItemStatus(it.id, QueuedItemStatus.PENDING, null) }
            pauseIfStillPausable(session.id, notStoredPauseReason(books.size, outcome.reason))
            return false
        }
    }

    queueNextPagesAndMark(session, fetchedPages)

    val fatalErrorMessages = fetchedPages.map { it.result }.filterIsInstance<ApiFetchResult.FatalError>().map { it.message }
    val externalErrors = fatalErrorMessages.size + fetchedPages.count { it.result is ApiFetchResult.PageError } + report.externalErrorsCount
    statePorts.sessionRepository.incrementSessionCounts(
        sessionId = session.id,
        harvestedDelta = books.size,
        scrapedDelta = books.size,
        successDelta = report.bookProcessSuccessCount,
        failureDelta = report.bookProcessFailureCount,
        externalErrorsDelta = externalErrors
    )

    val duration = now() - startTime
    logger.i {
        "Completed batch of ${pending.size} pages for session ${session.id} in ${duration.inWholeMilliseconds}ms. " +
        "Success books fetched: ${books.size}, " +
        "Stored success: ${report.bookProcessSuccessCount}, " +
        "Stored failure: ${report.bookProcessFailureCount}"
    }

    engineObserver.onBatchScraped(session.id, report.bookProcessSuccessCount, report.bookProcessFailureCount, externalErrors)

    if (fatalErrorMessages.isNotEmpty()) {
        val pauseReason = apiPauseReason(fatalErrorMessages)
        logger.w(pauseReason)
        pauseIfStillPausable(session.id, pauseReason)
        return false
    }

    return true
}

/** A queued page and what the source answered for it. */
internal data class FetchedPage(val page: ApiPage, val result: ApiFetchResult) {

    /** The books of the page, each recorded as collected by [initiatedBy]. */
    fun collectedBooks(initiatedBy: String): List<CollectedBook> = when (result) {
        is ApiFetchResult.Success -> result.books.map { book ->
            val bookInfo = when (val info = book.bookInfo) {
                is ScrapedBookInfo -> info.copy(collectedBy = initiatedBy)
                is ApiBookInfo -> info.copy(collectedBy = initiatedBy)
            }
            book.copy(bookInfo = bookInfo)
        }
        is ApiFetchResult.PageError, is ApiFetchResult.FatalError -> emptyList()
    }
}

/**
 * Queues the pages that follow a stored batch, then marks its pages. In this order: a crash in between fetches the batch
 * again, where the other order would leave a finished page with nothing after it, and the session would end there.
 */
context(statePorts: ApiIntegrationStatePorts)
private suspend fun queueNextPagesAndMark(session: ApiCollection, fetchedPages: List<FetchedPage>) {
    val queued = statePorts.queueRepository.getQueuedItems(session.id).filterIsInstance<ApiPage>()
    val nextPages = nextPageIndexes(queued, fetchedPages).map { pageIndex ->
        ApiPage(
            id = "${session.id}_page_$pageIndex",
            sessionId = session.id,
            page = pageIndex,
            status = QueuedItemStatus.PENDING,
            errorMessage = null
        )
    }
    if (nextPages.isNotEmpty()) {
        statePorts.queueRepository.insertQueuedItems(nextPages)
    }

    fetchedPages.forEach { (page, result) ->
        when (result) {
            is ApiFetchResult.Success -> statePorts.queueRepository.updateItemStatus(page.id, QueuedItemStatus.COMPLETED, null)
            is ApiFetchResult.PageError -> {
                logger.w { "Session ${session.id} integration API encountered page error: ${result.message}" }
                statePorts.queueRepository.updateItemStatus(page.id, QueuedItemStatus.FAILED, result.message)
            }
            is ApiFetchResult.FatalError -> {
                logger.e { "Session ${session.id} integration API encountered fatal error: ${result.message}" }
                statePorts.queueRepository.updateItemStatus(page.id, QueuedItemStatus.PENDING, result.message)
            }
        }
    }
}

/**
 * The pages to queue after a batch: one for each of its pages that another may follow, so as many stay in flight.
 *
 * They continue after the highest page [queued] so far, never at `page + concurrency`: a resume may change the
 * concurrency, and a fixed step would then jump over pages.
 *
 * A page that could not be read is followed too, unless it ends a row of [MAX_FAILED_PAGES_IN_A_ROW]: a source that
 * refuses every page past its last one would otherwise be asked for ever.
 */
internal fun nextPageIndexes(queued: List<ApiPage>, fetchedPages: List<FetchedPage>): List<Int> {
    val failed = queued.filter { it.status == QueuedItemStatus.FAILED }.map { it.page }.toSet() +
        fetchedPages.filter { it.result is ApiFetchResult.PageError }.map { it.page.page }
    val followed = fetchedPages.count { (page, result) ->
        when (result) {
            is ApiFetchResult.Success -> result.books.isNotEmpty() && !result.isLastPage
            is ApiFetchResult.PageError -> (0 until MAX_FAILED_PAGES_IN_A_ROW).any { (page.page - it) !in failed }
            is ApiFetchResult.FatalError -> false
        }
    }
    val highest = (queued + fetchedPages.map { it.page }).maxOf { it.page }
    return (1..followed).map { highest + it }
}

/** Why a session ended PARTIALLY_COMPLETED: which pages could not be read, and what the source said (each message once). */
internal fun failedPagesReason(failedPages: List<ApiPage>): String {
    // The user counts pages from 1.
    val numbers = failedPages.map { it.page + 1 }.sorted().joinToString(", ")
    val pages = if (failedPages.size == 1) "Page $numbers" else "Pages $numbers"
    val causes = failedPages.mapNotNull { it.errorMessage?.trim()?.trimEnd('.') }.filter { it.isNotEmpty() }.distinct()
    val because = if (causes.isEmpty()) "" else ": ${causes.joinToString("; ")}"
    return "$pages could not be read$because."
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

    return catch({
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
    }) { err ->
        ApiFetchResult.FatalError.GenericError(err.message ?: "Unknown API network error")
    }
}


