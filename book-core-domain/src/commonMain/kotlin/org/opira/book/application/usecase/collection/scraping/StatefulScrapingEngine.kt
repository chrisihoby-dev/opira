package org.opira.book.application.usecase.collection.scraping

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionStartedObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingResumePorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStartPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingWorkerPorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusCasUpdater
import org.opira.book.application.ports.outbound.collection.session.ProcessingItemsReverter
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseReleaser
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.session.acquirePausedSession
import org.opira.book.application.usecase.collection.session.acquireSession
import org.opira.book.application.usecase.collection.session.applyAskedPace
import org.opira.book.application.usecase.collection.session.newWorkerId
import org.opira.book.application.usecase.collection.session.runLeasedSession
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTING
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES

private val logger = Logger.withTag("StatefulScrapingEngine")

/**
 * Initiates and orchestrates a stateful web scraping collection session.
 *
 * Concurrently executes the catalog harvester producer and the queue worker
 * consumer within a structured coroutine scope, protected by a distributed lease.
 */
context(
    ports: ScrapingStartPorts,
    harvestCatalog: SearchCatalogHarvester,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer,
    recordRuntime: SessionRuntimeRecorder
)
suspend fun startStatefulScraping(session: WebScrape) {
    val workerId = newWorkerId()
    if (!acquireSession(session.id, workerId)) {
        logger.w { "Failed to acquire lease for session ${session.id}. Another worker may be processing it." }
        return
    }

    logger.i { "Starting stateful scraping session: ${session.id} on $workerId (type: ${session::class.simpleName})" }
    ports.onSessionStarted(session.id, session::class.simpleName ?: "Unknown")

    runScrapingWorker(session.id, workerId) {
        ports.updateSessionStatus(session.id, HARVESTING)
        session
    }
}

/**
 * An admin's pause of an active session, in one atomic step: the session becomes PAUSED (with no reason) only if it is
 * still pausable. Only then is the pause reported. The owning worker sees the status change, cancels its jobs and gives its
 * lease back itself: until then a resume waits, so the session never has two workers.
 *
 * The route checked [canPause][org.opira.book.domain.model.book.scraped.canPause] before calling this, but the engine
 * keeps running: a session that completed, failed or was paused by the engine since then keeps that status, and the
 * caller learns which one through [PauseOutcome.NotPaused].
 */
context(
    sessions: CollectionSessionProvider,
    pauser: CollectionSessionPauseCasUpdater,
    pausedObserver: SessionPausedObserver
)
suspend fun pauseStatefulScraping(sessionId: String): PauseOutcome {
    if (!pauser.compareAndPause(sessionId, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = null)) {
        val currentStatus = sessions.getSession(sessionId)?.status
        logger.i { "Session $sessionId is ${currentStatus ?: "gone"}, no longer pausable; the admin's pause is not applied." }
        return PauseOutcome.NotPaused(currentStatus)
    }
    pausedObserver.onSessionPaused(sessionId)
    return PauseOutcome.Paused
}

/**
 * Resumes a previously paused scraping session.
 * Protected by a distributed lease: waits for the worker that ran the session to give it back.
 *
 * @param concurrency How many URLs to read at once from now on; `null` keeps the stored value.
 * @param delayMs The pause before each request from now on; `null` keeps the stored value.
 */
context(
    ports: ScrapingResumePorts,
    harvestCatalog: SearchCatalogHarvester,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer,
    recordRuntime: SessionRuntimeRecorder
)
suspend fun resumeStatefulScraping(sessionId: String, concurrency: Int? = null, delayMs: Long? = null) {
    if (ports.getSession(sessionId) !is WebScrape) {
        logger.w { "Cannot resume session $sessionId because it is gone or not a web scrape session" }
        return
    }

    val workerId = newWorkerId()
    if (!acquirePausedSession(sessionId, workerId)) return

    runScrapingWorker(sessionId, workerId) {
        takeUpPausedSession(sessionId, workerId)?.also { applyAskedPace(sessionId, concurrency, delayMs) }
    }
}

/**
 * Moves a paused session, whose lease this worker holds, back to its running status. Read again here: the worker that has
 * just stopped may have finished the harvest since the pause.
 *
 * @return the session to run, or `null` if it is no longer paused.
 */
context(
    sessions: CollectionSessionProvider,
    status: CollectionSessionStatusCasUpdater,
    queue: ProcessingItemsReverter,
    observer: SessionStartedObserver
)
private suspend fun takeUpPausedSession(sessionId: String, workerId: String): WebScrape? {
    val session = sessions.getSession(sessionId)
    if (session !is WebScrape) return null

    val newStatus = if (session.isHarvestingComplete) IN_PROGRESS else HARVESTING
    if (!status.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = newStatus)) {
        logger.w { "Failed to resume session $sessionId. It is no longer PAUSED." }
        return null
    }

    logger.i { "Resuming stateful scraping session: $sessionId on $workerId" }
    observer.onSessionStarted(sessionId, session::class.simpleName ?: "Unknown")
    returnInFlightItemsToQueue(sessionId)
    return session
}

/** Harvests (unless that is done) and works through the queue, as the only worker of the session. */
context(
    ports: ScrapingWorkerPorts,
    releaser: SessionLeaseReleaser,
    harvestCatalog: SearchCatalogHarvester,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer,
    recordRuntime: SessionRuntimeRecorder
)
private suspend fun runScrapingWorker(sessionId: String, workerId: String, begin: suspend () -> WebScrape?) =
    runLeasedSession(
        sessionId = sessionId,
        workerId = workerId,
        pause = { reason -> pauseAndStop(sessionId, reason) },
        begin = begin,
        work = { session -> harvestAndProcessQueue(session, workerId) },
    )

context(
    ports: ScrapingWorkerPorts,
    harvestCatalog: SearchCatalogHarvester,
    convertUrls: ScopedUrlToScrapedItemConverter,
    storeBooks: CollectedBookStorer
)
private fun CoroutineScope.harvestAndProcessQueue(session: WebScrape, workerId: String) {
    val workerJob = coroutineContext[Job]
    launch { executeHarvesting(session, workerJob) }
    launch { processScrapingQueue(session.id, workerId) }
}

/**
 * Items claimed by a worker that was paused, cancelled or killed stay `PROCESSING` forever, because the queue
 * loop only claims `PENDING` items. The resuming worker owns the lease at this point, so it is safe to return
 * them to the queue before processing continues.
 */
context(queue: ProcessingItemsReverter)
private suspend fun returnInFlightItemsToQueue(sessionId: String) {
    val reverted = queue.revertProcessingItems(sessionId)
    if (reverted > 0) {
        logger.i { "Returned $reverted in-flight item(s) to PENDING for resumed session $sessionId" }
    }
}
