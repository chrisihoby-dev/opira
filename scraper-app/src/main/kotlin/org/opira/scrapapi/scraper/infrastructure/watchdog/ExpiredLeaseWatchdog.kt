package org.opira.scrapapi.scraper.infrastructure.watchdog

import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.slf4j.LoggerFactory

private const val DEFAULT_WATCHDOG_INTERVAL_SECONDS = 30L
val DEFAULT_WATCHDOG_INTERVAL: Duration = DEFAULT_WATCHDOG_INTERVAL_SECONDS.seconds

@Suppress("TooGenericExceptionCaught")
fun CoroutineScope.launchExpiredLeaseWatchdog(
    reconcileUseCase: ReconcileOrphanedSessionsUseCase,
    interval: Duration = DEFAULT_WATCHDOG_INTERVAL
): Job {
    val logger = LoggerFactory.getLogger("ExpiredLeaseWatchdog")
    return launch {
        logger.info("Expired lease watchdog started with interval: {}", interval)
        while (isActive) {
            try {
                delay(interval)
                val summary = reconcileUseCase(
                    ReconcileOrphanedSessionsUseCase.HEARTBEAT_TIMEOUT_PAUSE_REASON
                )
                if (summary.totalReconciled > 0) {
                    logger.warn(
                        "Reaped {} orphaned session(s) with expired leases ({} paused, {} failed)",
                        summary.totalReconciled,
                        summary.pausedCount,
                        summary.failedCount
                    )
                }
            } catch (e: CancellationException) {
                logger.info("Expired lease watchdog cancelled gracefully.")
                throw e
            } catch (t: Throwable) {
                logger.error("Unexpected error in expired lease watchdog cycle", t)
            }
        }
    }
}
