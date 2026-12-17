package org.opira.book.application.usecase.collection.api

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlin.math.absoluteValue
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.usecase.utils.logCompletion
import org.opira.book.application.usecase.utils.recordRuntimeSafely
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus

private val logger = Logger.withTag("StatefulApiIntegrationEngine")
private const val MIN_CONCURRENCY = 1
private const val LEASE_DURATION_MS = 30_000L
private const val WATCHDOG_TICK_MS = 10_000L

/**
 * Initiates and orchestrates a stateful API collection session protected by a distributed lease.
 *
 * Seeds initial pagination items into the queue based on session concurrency to establish
 * a sliding window, updates session status to IN_PROGRESS, launches a lease heartbeat renewal
 * watchdog, and executes the queue processor loop.
 *
 * @param session The API collection session configuration and query details.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun startStatefulApiIntegration(session: ApiCollection) {
    val startInstant = now()
    val workerId = "worker-${Random.nextLong().absoluteValue}"

    val acquired = statePorts.leaseManager.acquireLease(session.id, workerId, LEASE_DURATION_MS)
    if (!acquired) {
        logger.w { "Failed to acquire lease for API session ${session.id}. Another worker may be processing it." }
        return
    }

    logger.i { "Starting stateful API integration session: ${session.id} on $workerId" }
    engineObserver.onSessionStarted(session.id, session::class.simpleName ?: "Unknown")

    val failure = try {
        catch({
            statePorts.sessionRepository.updateSessionStatus(session.id, IN_PROGRESS)

            // Seed pages based on concurrency to establish the sliding window
            val concurrency = session.concurrency.coerceAtLeast(MIN_CONCURRENCY)
            val initialPages = (0 until concurrency).map { pageIndex ->
                ApiPage(
                    id = "${session.id}_page_$pageIndex",
                    sessionId = session.id,
                    page = pageIndex,
                    status = QueuedItemStatus.PENDING,
                    errorMessage = null
                )
            }
            statePorts.queueRepository.insertQueuedItems(initialPages)

            coroutineScope {
                val watchdogJob = launchWatchdog(session.id, workerId, statePorts)
                launch { recordRuntimeSafely(session.id, statePorts.runtimeRecorder) }
                try {
                    processApiIntegrationQueue(session.id)
                } finally {
                    watchdogJob.cancel()
                }
            }
            null
        }) { cause -> cause }
    } finally {
        // Released on every way out, a cancellation included: `catch` lets the cancellation through.
        statePorts.leaseManager.releaseLease(session.id, workerId)
    }
    logCompletion(startInstant, "api-collection/${session.id}", cause = failure)
}

/**
 * Resumes a previously paused API collection session protected by a distributed lease.
 *
 * Acquires a distributed lease, atomically transitions session status from PAUSED to IN_PROGRESS
 * via CAS, launches a lease heartbeat renewal watchdog, and resumes queue processing.
 *
 * @param sessionId The identifier of the API collection session to resume.
 */
context(
    statePorts: ApiIntegrationStatePorts,
    executionPorts: ApiIntegrationExecutionPorts,
    engineObserver: ApiIntegrationEngineObserver
)
suspend fun resumeStatefulApiIntegration(sessionId: String) {
    val session = statePorts.sessionRepository.getSession(sessionId) ?: return
    val workerId = "worker-${Random.nextLong().absoluteValue}"

    val acquired = statePorts.leaseManager.acquireLease(sessionId, workerId, LEASE_DURATION_MS)
    if (!acquired) {
        logger.w { "Failed to acquire lease to resume API session $sessionId. Another worker may be processing it." }
        return
    }

    logger.i { "Resuming stateful API integration session: $sessionId on $workerId" }
    engineObserver.onSessionStarted(sessionId, session::class.simpleName ?: "Unknown")

    val success = statePorts.sessionRepository.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = IN_PROGRESS)
    if (!success) {
        statePorts.leaseManager.releaseLease(sessionId, workerId)
        logger.w { "Cannot resume API integration session $sessionId because its status is ${session.status}" }
        return
    }

    try {
        catch({
            // In-flight pages left by a stopped worker are never re-claimed unless returned to PENDING first.
            val reverted = statePorts.queueRepository.revertProcessingItems(sessionId)
            if (reverted > 0) logger.i { "Returned $reverted in-flight page(s) to PENDING for resumed API session $sessionId" }
            coroutineScope {
                val watchdogJob = launchWatchdog(sessionId, workerId, statePorts)
                launch { recordRuntimeSafely(sessionId, statePorts.runtimeRecorder) }
                try {
                    processApiIntegrationQueue(sessionId)
                } finally {
                    watchdogJob.cancel()
                }
            }
        }) { }
    } finally {
        // Released on every way out, a cancellation included: `catch` lets the cancellation through.
        statePorts.leaseManager.releaseLease(sessionId, workerId)
    }
}

private fun CoroutineScope.launchWatchdog(
    sessionId: String,
    workerId: String,
    statePorts: ApiIntegrationStatePorts
): Job = launch {
    while (isActive && checkWatchdogStatus(sessionId, workerId, statePorts, this@launchWatchdog)) {
        delay(WATCHDOG_TICK_MS.milliseconds)
    }
}

private suspend fun checkWatchdogStatus(
    sessionId: String,
    workerId: String,
    statePorts: ApiIntegrationStatePorts,
    scopeToCancel: CoroutineScope
): Boolean {
    val status = statePorts.sessionRepository.getSession(sessionId)?.status
    if (status == PAUSED) {
        logger.i { "Session $sessionId was paused. Shutting down worker $workerId gracefully." }
        scopeToCancel.cancel(CancellationException("Session paused via database state"))
        return false
    }
    val renewed = statePorts.leaseManager.renewLease(sessionId, workerId, LEASE_DURATION_MS)
    if (!renewed) {
        logger.w { "Lost lease for API session $sessionId. Shutting down worker $workerId." }
        scopeToCancel.cancel(CancellationException("Lease lost or expired"))
    }
    return renewed
}
