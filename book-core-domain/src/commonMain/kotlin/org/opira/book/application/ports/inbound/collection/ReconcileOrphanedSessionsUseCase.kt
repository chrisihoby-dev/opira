package org.opira.book.application.ports.inbound.collection

/**
 * Summary metrics of an orphaned session reconciliation operation.
 *
 * @property totalReconciled Total number of active sessions processed.
 * @property pausedCount Number of sessions transitioned to PAUSED (resumable).
 * @property failedCount Number of sessions transitioned to FAILED (non-resumable).
 */
data class ReconciliationSummary(
    val totalReconciled: Int,
    val pausedCount: Int,
    val failedCount: Int
) {
    companion object {
        val EMPTY = ReconciliationSummary(totalReconciled = 0, pausedCount = 0, failedCount = 0)
    }
}

/**
 * Inbound port for reconciling orphaned sessions left behind after an unexpected server shutdown or crash.
 */
fun interface ReconcileOrphanedSessionsUseCase {
    /**
     * Identifies active orphaned sessions, which no worker holds any more, and transitions them to PAUSED (if resumable)
     * or FAILED (if non-resumable). Safe to run on several instances at once.
     *
     * @param pauseReason Explanatory message recorded for paused sessions.
     * @return [ReconciliationSummary] with counts of reconciled sessions.
     */
    suspend operator fun invoke(pauseReason: String): ReconciliationSummary

    /**
     * Default overload using standard server restart pause reason.
     */
    suspend operator fun invoke(): ReconciliationSummary = invoke(DEFAULT_RESTART_PAUSE_REASON)

    companion object {
        const val DEFAULT_RESTART_PAUSE_REASON = "Interrupted by server restart — ready to resume"
        const val HEARTBEAT_TIMEOUT_PAUSE_REASON = "Worker heartbeat timeout — ready to resume"
    }
}
