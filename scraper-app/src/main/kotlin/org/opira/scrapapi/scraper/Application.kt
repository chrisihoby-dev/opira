package org.opira.scrapapi.scraper

import io.ktor.server.application.Application
import io.ktor.server.netty.EngineMain
import io.ktor.server.plugins.di.dependencies
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.opira.common.utils.loadDotEnvIfPresent
import org.opira.scrapapi.scraper.adapters.inbound.configureScraperRouting
import org.opira.scrapapi.scraper.infrastructure.config.configureContext
import org.opira.scrapapi.scraper.infrastructure.watchdog.launchExpiredLeaseWatchdog
import org.slf4j.LoggerFactory

fun main(args: Array<String>) {
    loadDotEnvIfPresent()
    EngineMain.main(args)
}

fun Application.module() {
    configureContext()
    reconcileOrphanedSessionsOnStartup()
    startExpiredLeaseWatchdog()
    configureScraperRouting()
}

fun Application.startExpiredLeaseWatchdog() {
    val reconcileUseCase: ReconcileOrphanedSessionsUseCase by dependencies
    launchExpiredLeaseWatchdog(reconcileUseCase = reconcileUseCase)
}

@Suppress("TooGenericExceptionCaught")
fun Application.reconcileOrphanedSessionsOnStartup() {
    val reconcileUseCase: ReconcileOrphanedSessionsUseCase by dependencies
    val logger = LoggerFactory.getLogger("StartupReconciliation")
    launch {
        try {
            val summary = reconcileUseCase()
            if (summary.totalReconciled > 0) {
                logger.info(
                    "Startup reconciliation complete: {} session(s) processed ({} paused, {} failed)",
                    summary.totalReconciled,
                    summary.pausedCount,
                    summary.failedCount
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            logger.error("Failed to reconcile orphaned sessions on startup", t)
        }
    }
}

