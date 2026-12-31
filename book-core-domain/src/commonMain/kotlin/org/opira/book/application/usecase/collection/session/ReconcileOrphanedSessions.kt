package org.opira.book.application.usecase.collection.session

import kotlin.time.Clock
import kotlin.time.Instant
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.opira.book.application.ports.inbound.collection.ReconciliationSummary
import org.opira.book.application.ports.outbound.collection.session.AbandonedSessionPauser
import org.opira.book.application.ports.outbound.collection.session.ActiveCollectionSessionsFetcher
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionFailureRecorder
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.canPause

private const val PENDING_ABORT_REASON = "Session aborted: Server terminated before collection could begin."
private const val PENDING_TIMEOUT_REASON = "Session aborted: Worker heartbeat lost before collection could begin."
private const val DEFAULT_ABORT_REASON = "Session aborted: Server terminated during non-resumable operation."
private const val DEFAULT_TIMEOUT_REASON = "Session aborted: Worker heartbeat lost during non-resumable operation."

/**
 * Pure domain use case for reconciling orphaned sessions after an unexpected server restart or crash.
 *
 * For each unresolved session:
 * 1. If the session is pausable ([CollectionSession.canPause] is true), transitions it to [CollectionSessionStatus.PAUSED]
 *    with a pause reason explaining the restart or timeout, allowing users to resume it from where it left off.
 * 2. If the session cannot be resumed (e.g. it never started from PENDING),
 *    transitions it to [CollectionSessionStatus.FAILED] with a diagnostic error message and records [endedAt].
 *
 * Several instances may recover the same session at once, and a worker may take it up in the meantime. So each change is
 * atomic: a session whose status changed since it was fetched, or that a worker holds again, is left alone and not
 * counted. The lease of the stopped worker is left to expire: the next worker takes it over.
 *
 * @param currentInstant The timestamp to record for failed sessions (defaults to current system time).
 * @param pauseReason Explanatory message recorded for paused sessions.
 * @return [ReconciliationSummary] with the total counts of paused and failed sessions.
 */
context(
    fetchActiveSessions: ActiveCollectionSessionsFetcher,
    pauseAbandoned: AbandonedSessionPauser,
    recordFailure: CollectionSessionFailureRecorder
)
suspend fun reconcileOrphanedSessions(
    currentInstant: Instant = Clock.System.now(),
    pauseReason: String = ReconcileOrphanedSessionsUseCase.DEFAULT_RESTART_PAUSE_REASON
): ReconciliationSummary {
    val activeSessions = fetchActiveSessions()
    if (activeSessions.isEmpty()) {
        return ReconciliationSummary.EMPTY
    }

    var pausedCount = 0
    var failedCount = 0
    val isHeartbeatTimeout = pauseReason == ReconcileOrphanedSessionsUseCase.HEARTBEAT_TIMEOUT_PAUSE_REASON

    for (session in activeSessions) {
        if (session.canPause) {
            // Atomic: the session may have ended, been paused or been resumed since it was fetched; it is then left alone.
            if (pauseAbandoned(session.id, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = pauseReason)) {
                pausedCount++
            }
        } else {
            val failureReason = resolveFailureReason(session, isHeartbeatTimeout = isHeartbeatTimeout)
            // Atomic: a worker may have taken the session since it was fetched; it is then left alone.
            val failed = recordFailure(
                sessionId = session.id,
                expected = session.status,
                error = failureReason,
                endedAt = currentInstant
            )
            if (failed) failedCount++
        }
    }

    return ReconciliationSummary(
        totalReconciled = activeSessions.size,
        pausedCount = pausedCount,
        failedCount = failedCount
    )
}

private fun resolveFailureReason(session: CollectionSession, isHeartbeatTimeout: Boolean): String = when {
    session.status == CollectionSessionStatus.PENDING ->
        if (isHeartbeatTimeout) PENDING_TIMEOUT_REASON else PENDING_ABORT_REASON
    else ->
        if (isHeartbeatTimeout) DEFAULT_TIMEOUT_REASON else DEFAULT_ABORT_REASON
}

