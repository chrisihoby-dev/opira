package org.opira.book.application.usecase.collection.scraping

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRevoker
import org.opira.book.application.usecase.utils.logCompletion
import org.opira.book.application.usecase.utils.recordRuntimeSafely
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTING
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import kotlin.math.absoluteValue
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds

private val logger = Logger.withTag("StatefulScrapingEngine")

private const val LEASE_DURATION_MS = 30_000L
private const val WATCHDOG_TICK_MS = 10_000L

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
    val startInstant = now()
    val workerId = "worker-${Random.nextLong().absoluteValue}"

    val acquired = statePorts.leaseManager.acquireLease(session.id, workerId, LEASE_DURATION_MS)
    if (!acquired) {
        logger.w { "Failed to acquire lease for session ${session.id}. Another worker may be processing it." }
        return
    }

    logger.i { "Starting stateful scraping session: ${session.id} on $workerId (type: ${session::class.simpleName})" }
    engineObserver.onSessionStarted(session.id, session::class.simpleName ?: "Unknown")

    val failure = try {
        catch({
            statePorts.sessionRepository.updateSessionStatus(session.id, HARVESTING)

            coroutineScope {
                val parentJob = coroutineContext[Job]
                val watchdogJob = launchWatchdog(session.id, workerId, statePorts)
                launch { recordRuntimeSafely(session.id, statePorts.runtimeRecorder) }

                val harvestingJob = launch {
                    executeHarvesting(
                        session = session,
                        parentJob = parentJob,
                        statePorts = statePorts,
                        executionPorts = executionPorts,
                        engineObserver = engineObserver
                    )
                }

                val queueJob = launch {
                    processScrapingQueue(
                        sessionId = session.id,
                        statePorts = statePorts,
                        executionPorts = executionPorts,
                        engineObserver = engineObserver
                    )
                }

                try {
                    harvestingJob.join()
                    queueJob.join()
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
    logCompletion(startInstant, session.id, cause = failure)
}

/**
 * An admin's pause of an active session, in one atomic step: the session becomes PAUSED (with no reason) only if it is
 * still pausable. Only then is its lease revoked and the pause reported; the owning worker's watchdog sees the status
 * change and cooperatively cancels its jobs.
 *
 * The route checked [canPause][org.opira.book.domain.model.book.scraped.canPause] before calling this, but the engine
 * keeps running: a session that completed, failed or was paused by the engine since then keeps that status, and the
 * caller learns which one through [PauseOutcome.NotPaused].
 */
context(
    sessionRepository: CollectionSessionRepository,
    scrapingEngineObserver: ScrapingEngineObserver,
    leaseRevoker: SessionLeaseRevoker
)
suspend fun pauseStatefulScraping(sessionId: String): PauseOutcome {
    if (!sessionRepository.compareAndPause(sessionId, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = null)) {
        val currentStatus = sessionRepository.getSession(sessionId)?.status
        logger.i { "Session $sessionId is ${currentStatus ?: "gone"}, no longer pausable; the admin's pause is not applied." }
        return PauseOutcome.NotPaused(currentStatus)
    }
    leaseRevoker.revokeLease(sessionId)
    scrapingEngineObserver.onSessionPaused(sessionId)
    return PauseOutcome.Paused
}

/**
 * Resumes a previously paused scraping session.
 * Protected by a distributed lease.
 */
context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
suspend fun resumeStatefulScraping(sessionId: String) {
    val session = statePorts.sessionRepository.getSession(sessionId) ?: return
    if (session !is WebScrape) {
        logger.w { "Cannot resume session $sessionId because it is not a web scrape session" }
        return
    }

    val workerId = "worker-${Random.nextLong().absoluteValue}"
    val acquired = statePorts.leaseManager.acquireLease(sessionId, workerId, LEASE_DURATION_MS)
    if (!acquired) {
        logger.w { "Failed to acquire lease to resume session $sessionId. Another worker may be processing it." }
        return
    }

    logger.i { "Resuming stateful scraping session: $sessionId on $workerId" }
    engineObserver.onSessionStarted(sessionId, session::class.simpleName ?: "Unknown")

    val newStatus = if (session.isHarvestingComplete) IN_PROGRESS else HARVESTING
    val success = statePorts.sessionRepository.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = newStatus)

    if (!success) {
        statePorts.leaseManager.releaseLease(sessionId, workerId)
        logger.w { "Failed to resume session $sessionId. It may not be in PAUSED statePorts." }
        return
    }

    try {
        catch({
            returnInFlightItemsToQueue(sessionId, statePorts)
            coroutineScope {
                val parentJob = coroutineContext[Job]
                val watchdogJob = launchWatchdog(sessionId, workerId, statePorts)
                launch { recordRuntimeSafely(sessionId, statePorts.runtimeRecorder) }

                try {
                    executeResumeJobs(
                        session = session,
                        newStatus = newStatus,
                        parentJob = parentJob
                    )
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

private fun CoroutineScope.launchWatchdog(
    sessionId: String,
    workerId: String,
    statePorts: ScrapingStatePorts
): Job = launch {
    while (isActive && checkWatchdogStatus(sessionId, workerId, statePorts, this@launchWatchdog)) {
        delay(WATCHDOG_TICK_MS.milliseconds)
    }
}

private suspend fun checkWatchdogStatus(
    sessionId: String,
    workerId: String,
    statePorts: ScrapingStatePorts,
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
        logger.w { "Lost lease for session $sessionId. Shutting down worker $workerId." }
        scopeToCancel.cancel(CancellationException("Lease lost or expired"))
    }
    return renewed
}

context(
    statePorts: ScrapingStatePorts,
    executionPorts: ScrapingExecutionPorts,
    engineObserver: ScrapingEngineObserver
)
private suspend fun CoroutineScope.executeResumeJobs(
    session: WebScrape,
    newStatus: CollectionSessionStatus,
    parentJob: Job?,
) {
    if (newStatus == HARVESTING) {
        val harvestingJob = launch {
            executeHarvesting(session, parentJob)
        }
        val queueJob = launch {
            processScrapingQueue(session.id)
        }
        harvestingJob.join()
        queueJob.join()
    } else {
        processScrapingQueue(session.id)
    }
}












