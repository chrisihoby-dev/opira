package org.opira.book.application.usecase.collection.scraping

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.usecase.collection.session.acquirePausedSession
import org.opira.book.application.usecase.collection.session.acquireSession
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
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
suspend fun startStatefulScraping(session: WebScrape) {
    val workerId = newWorkerId()
    if (!acquireSession(session.id, workerId, leases = statePorts.leaseManager)) {
        logger.w { "Failed to acquire lease for session ${session.id}. Another worker may be processing it." }
        return
    }

    logger.i { "Starting stateful scraping session: ${session.id} on $workerId (type: ${session::class.simpleName})" }
    engineObserver.onSessionStarted(session.id, session::class.simpleName ?: "Unknown")

    runScrapingWorker(session.id, workerId) {
        statePorts.sessionRepository.updateSessionStatus(session.id, HARVESTING)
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
 */
context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
suspend fun resumeStatefulScraping(sessionId: String) {
    if (statePorts.sessionRepository.getSession(sessionId) !is WebScrape) {
        logger.w { "Cannot resume session $sessionId because it is gone or not a web scrape session" }
        return
    }

    val workerId = newWorkerId()
    val sessions = statePorts.sessionRepository
    if (!acquirePausedSession(sessionId, workerId, sessions = sessions, leases = statePorts.leaseManager, pauser = sessions)) return

    runScrapingWorker(sessionId, workerId) { takeUpPausedSession(sessionId, workerId) }
}

/**
 * Moves a paused session, whose lease this worker holds, back to its running status. Read again here: the worker that has
 * just stopped may have finished the harvest since the pause.
 *
 * @return the session to run, or `null` if it is no longer paused.
 */
context(
    statePorts: ScrapingStatePorts,
    engineObserver: ScrapingEngineObserver
)
private suspend fun takeUpPausedSession(sessionId: String, workerId: String): WebScrape? {
    val session = statePorts.sessionRepository.getSession(sessionId)
    if (session !is WebScrape) return null

    val newStatus = if (session.isHarvestingComplete) IN_PROGRESS else HARVESTING
    if (!statePorts.sessionRepository.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = newStatus)) {
        logger.w { "Failed to resume session $sessionId. It is no longer PAUSED." }
        return null
    }

    logger.i { "Resuming stateful scraping session: $sessionId on $workerId" }
    engineObserver.onSessionStarted(sessionId, session::class.simpleName ?: "Unknown")
    returnInFlightItemsToQueue(sessionId, statePorts)
    return session
}

/** Harvests (unless that is done) and works through the queue, as the only worker of the session. */
context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
private suspend fun runScrapingWorker(sessionId: String, workerId: String, begin: suspend () -> WebScrape?) =
    runLeasedSession(
        sessionId = sessionId,
        workerId = workerId,
        pause = { reason -> pauseAndStop(sessionId, reason) },
        begin = begin,
        work = { session -> harvestAndProcessQueue(session, workerId) },
        sessions = statePorts.sessionRepository,
        renewer = statePorts.leaseManager,
        releaser = statePorts.leaseManager,
        recordRuntime = statePorts.runtimeRecorder,
    )

context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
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
private suspend fun returnInFlightItemsToQueue(sessionId: String, statePorts: ScrapingStatePorts) {
    val reverted = statePorts.queueRepository.revertProcessingItems(sessionId)
    if (reverted > 0) {
        logger.i { "Returned $reverted in-flight item(s) to PENDING for resumed session $sessionId" }
    }
}
