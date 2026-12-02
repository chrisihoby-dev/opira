package org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry

import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import kotlin.time.Clock.System.now

/**
 * Adapter that bridges domain events to OpenTelemetry metrics statelessly.
 */
class OpenTelemetryScrapingObserver(
    private val sessionRepository: CollectionSessionRepository
) : ScrapingEngineObserver, ApiIntegrationEngineObserver {

    private val meter = GlobalOpenTelemetry.get().getMeter("scraper-app")

    private val targetKey = AttributeKey.stringKey("target")
    private val statusKey = AttributeKey.stringKey("status")

    private val sessionsStarted = meter.counterBuilder("scraper.sessions.started.total")
        .setDescription("Number of sessions started")
        .setUnit("{session}")
        .build()

    private val itemsHarvested = meter.counterBuilder("scraper.items.harvested.total")
        .setDescription("Number of items harvested")
        .setUnit("{item}")
        .build()

    private val itemsScrapedSuccess = meter.counterBuilder("scraper.items.scraped.success.total")
        .setDescription("Number of items successfully scraped")
        .setUnit("{item}")
        .build()

    private val itemsScrapedFailure = meter.counterBuilder("scraper.items.scraped.failure.total")
        .setDescription("Number of items failed during scraping")
        .setUnit("{item}")
        .build()

    private val externalErrorsCounter = meter.counterBuilder("scraper.external.api.errors.total")
        .setDescription("Number of external API/network errors encountered")
        .setUnit("{error}")
        .build()

    private val sessionsEnded = meter.counterBuilder("scraper.sessions.ended")
        .setDescription("Number of sessions ended by status")
        .setUnit("{session}")
        .build()

    private val sessionDuration = meter.histogramBuilder("scraper.session.duration")
        .setDescription("Duration of scraping sessions")
        .setUnit("ms")
        .ofLongs()
        .build()

    override suspend fun onSessionStarted(sessionId: String, target: String) {
        sessionsStarted.add(1, Attributes.of(targetKey, target))
    }

    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {
        val target = getTarget(sessionId)
        itemsHarvested.add(count.toLong(), Attributes.of(targetKey, target))
    }

    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {
        val target = getTarget(sessionId)
        val attr = Attributes.of(targetKey, target)

        itemsScrapedSuccess.add(successCount.toLong(), attr)
        itemsScrapedFailure.add(failureCount.toLong(), attr)
        externalErrorsCounter.add(externalErrors.toLong(), attr)
    }

    override suspend fun onSessionCompleted(sessionId: String) {
        endSession(sessionId, "completed")
    }

    override suspend fun onSessionFailed(sessionId: String, error: String) {
        endSession(sessionId, "failed")
    }

    override suspend fun onSessionPaused(sessionId: String) {
        endSession(sessionId, "paused")
    }

    private suspend fun endSession(sessionId: String, status: String) {
        val session = sessionRepository.getSession(sessionId) ?: return
        val target = session::class.simpleName ?: "Unknown"

        val attrs = Attributes.builder()
            .put(targetKey, target)
            .put(statusKey, status)
            .build()

        sessionsEnded.add(1, attrs)

        val durationMs = now().toEpochMilliseconds() - session.startedAt.toEpochMilliseconds()
        if (durationMs > 0) {
            sessionDuration.record(durationMs, attrs)
        }
    }

    private suspend fun getTarget(sessionId: String): String {
        val session = sessionRepository.getSession(sessionId)
        return session?.let { it::class.simpleName } ?: "Unknown"
    }
}
