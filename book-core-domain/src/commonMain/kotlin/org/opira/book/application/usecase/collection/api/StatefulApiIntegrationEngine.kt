package org.opira.book.application.usecase.collection.api

import co.touchlab.kermit.Logger
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.usecase.collection.session.acquirePausedSession
import org.opira.book.application.usecase.collection.session.acquireSession
import org.opira.book.application.usecase.collection.session.newWorkerId
import org.opira.book.application.usecase.collection.session.runLeasedSession
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus

private val logger = Logger.withTag("StatefulApiIntegrationEngine")
private const val MIN_CONCURRENCY = 1

/**
 * Initiates and orchestrates a stateful API collection session protected by a distributed lease.
 *
 * Seeds initial pagination items into the queue based on session concurrency to establish
 * a sliding window, updates session status to IN_PROGRESS, and executes the queue processor loop
 * while the lease is kept alive.
 *
 * @param session The API collection session configuration and query details.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun startStatefulApiIntegration(session: ApiCollection) {
    val workerId = newWorkerId()
    if (!acquireSession(session.id, workerId, leases = statePorts.leaseManager)) {
        logger.w { "Failed to acquire lease for API session ${session.id}. Another worker may be processing it." }
        return
    }

    logger.i { "Starting stateful API integration session: ${session.id} on $workerId" }
    engineObserver.onSessionStarted(session.id, session::class.simpleName ?: "Unknown")

    runApiWorker(session.id, workerId) {
        statePorts.sessionRepository.updateSessionStatus(session.id, IN_PROGRESS)
        statePorts.queueRepository.insertQueuedItems(firstPages(session))
        session
    }
}

/** The first pages, as many as are fetched at once, to establish the sliding window. */
private fun firstPages(session: ApiCollection): List<ApiPage> =
    (0 until session.concurrency.coerceAtLeast(MIN_CONCURRENCY)).map { pageIndex ->
        ApiPage(
            id = "${session.id}_page_$pageIndex",
            sessionId = session.id,
            page = pageIndex,
            status = QueuedItemStatus.PENDING,
            errorMessage = null
        )
    }

/**
 * Resumes a previously paused API collection session protected by a distributed lease.
 *
 * Waits for the worker that ran the session to give the lease back, atomically transitions session status from PAUSED to
 * IN_PROGRESS via CAS, and resumes queue processing.
 *
 * @param sessionId The identifier of the API collection session to resume.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun resumeStatefulApiIntegration(sessionId: String) {
    val workerId = newWorkerId()
    val sessions = statePorts.sessionRepository
    if (!acquirePausedSession(sessionId, workerId, sessions = sessions, leases = statePorts.leaseManager, pauser = sessions)) return

    runApiWorker(sessionId, workerId) { takeUpPausedSession(sessionId, workerId) }
}

/**
 * Moves a paused session, whose lease this worker holds, back to IN_PROGRESS.
 *
 * @return the session to run, or `null` if it is no longer paused.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun takeUpPausedSession(sessionId: String, workerId: String): ApiCollection? {
    val session = statePorts.sessionRepository.getSession(sessionId)
    if (session !is ApiCollection ||
        !statePorts.sessionRepository.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = IN_PROGRESS)
    ) {
        logger.w { "Cannot resume API integration session $sessionId: it is no longer PAUSED, or not an API session." }
        return null
    }

    logger.i { "Resuming stateful API integration session: $sessionId on $workerId" }
    engineObserver.onSessionStarted(sessionId, session::class.simpleName ?: "Unknown")

    // In-flight pages left by a stopped worker are never re-claimed unless returned to PENDING first.
    val reverted = statePorts.queueRepository.revertProcessingItems(sessionId)
    if (reverted > 0) logger.i { "Returned $reverted in-flight page(s) to PENDING for resumed API session $sessionId" }
    return session
}

/** Works through the queue, as the only worker of the session. */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
private suspend fun runApiWorker(sessionId: String, workerId: String, begin: suspend () -> ApiCollection?) =
    runLeasedSession(
        sessionId = sessionId,
        workerId = workerId,
        pause = { reason -> pauseIfStillPausable(sessionId, reason) },
        begin = begin,
        work = { session -> processApiIntegrationQueue(session.id, workerId) },
        sessions = statePorts.sessionRepository,
        leases = statePorts.leaseManager,
        recordRuntime = statePorts.runtimeRecorder,
    )
