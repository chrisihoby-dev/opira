package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.resolve
import kotlinx.coroutines.launch
import org.opira.book.application.ports.inbound.collection.GetCollectedItemsUseCase
import org.opira.book.application.ports.inbound.collection.GetCollectionSessionUseCase
import org.opira.book.application.ports.inbound.collection.ListCollectionSessionsUseCase
import org.opira.book.application.ports.inbound.collection.PauseCollectionUseCase
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.opira.book.application.ports.inbound.collection.ResumeCollectionUseCase
import org.opira.book.application.ports.inbound.collection.StartCollectionUseCase
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.UrlScraperSelector
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.getCollectedItemsFromUrls
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.application.usecase.collection.session.getCollectionSession
import org.opira.book.application.usecase.collection.session.listCollectionSessions
import org.opira.book.application.usecase.collection.session.reconcileOrphanedSessions
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.dataSource
import org.opira.scrapapi.scraper.adapters.inbound.collection.handler.CollectionHandler
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.CheckedCollectionStart
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.CollectionService
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.GOOGLE_BOOKS_DEFAULT_DELAY_MS
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.GOOGLE_BOOKS_MAX_CONCURRENCY
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.GOOGLE_BOOKS_MIN_CONCURRENCY
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.GOOGLE_BOOKS_MIN_DELAY_MS
import org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.CollectionStrategyRegistry
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.PostgresActiveSessionLeaseRepository
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.PostgresCollectionQueueRepository
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.PostgresCollectionSessionRepository
import org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry.OpenTelemetryScrapingObserver

fun DependencyRegistry.sharedCollectionModule() {
    provide<ActiveSessionLeaseRepository> {
        PostgresActiveSessionLeaseRepository(database = resolve())
    }

    provide {
        PostgresCollectionSessionRepository(database = resolve())
    }

    provide<CollectionSessionRepository> {
        resolve<PostgresCollectionSessionRepository>()
    }

    provide<SessionRuntimeRecorder> {
        val sessionRepository = resolve<PostgresCollectionSessionRepository>()
        val build = resolveBuildIdentity()
        SessionRuntimeRecorder { sessionId ->
            sessionRepository.recordSessionRuntime(sessionId, build = build)
        }
    }

    provide<CollectionQueueRepository> {
        PostgresCollectionQueueRepository(database = resolve())
    }

    provide<OpenTelemetryScrapingObserver> {
        OpenTelemetryScrapingObserver(sessionRepository = resolve())
    }

    provide<ScrapingEngineObserver> {
        resolve<OpenTelemetryScrapingObserver>()
    }

    provide<ApiIntegrationEngineObserver> {
        resolve<OpenTelemetryScrapingObserver>()
    }

    provide<CollectionStrategyRegistry> {
        CollectionStrategyRegistry(
            scrapingStrategies = mapOf(
                DataSource.BOOKS_TO_SCRAPE to resolve("books-to-scrape")
            ),
            apiCollectionStrategy = resolve()
        )
    }

    provide<StartCollectionUseCase> {
        val sessionRepository = resolve<CollectionSessionRepository>()
        val registry = resolve<CollectionStrategyRegistry>()
        StartCollectionUseCase { target ->
            val session = sessionRepository.createSession(target)
            launch {
                registry.start(session)
            }
            session.id
        }
    }

    provide<PauseCollectionUseCase> {
        val sessionRepository = resolve<CollectionSessionRepository>()
        val scrapingEngineObserver = resolve<ScrapingEngineObserver>()
        val leaseRepository = resolve<ActiveSessionLeaseRepository>()
        PauseCollectionUseCase { sessionId ->
            pauseStatefulScraping(
                sessionId = sessionId,
                sessionRepository = sessionRepository,
                scrapingEngineObserver = scrapingEngineObserver,
                leaseRevoker = leaseRepository
            )
        }
    }

    provide<ResumeCollectionUseCase> {
        val sessionRepository = resolve<CollectionSessionRepository>()
        val registry = resolve<CollectionStrategyRegistry>()
        ResumeCollectionUseCase { sessionId, concurrency, delayMs ->
            val session = sessionRepository.getSession(sessionId)
            if (session != null) {
                val effectiveConcurrency = if (session.dataSource == DataSource.GOOGLE_BOOKS) {
                    concurrency?.coerceIn(GOOGLE_BOOKS_MIN_CONCURRENCY, GOOGLE_BOOKS_MAX_CONCURRENCY)
                } else {
                    concurrency
                }
                val effectiveDelayMs = if (session.dataSource == DataSource.GOOGLE_BOOKS) {
                    delayMs?.let { if (it <= 0L) GOOGLE_BOOKS_DEFAULT_DELAY_MS else it.coerceAtLeast(GOOGLE_BOOKS_MIN_DELAY_MS) }
                } else {
                    delayMs
                }
                if (effectiveConcurrency != null || effectiveDelayMs != null) {
                    sessionRepository.updateSessionConfig(sessionId, effectiveConcurrency, effectiveDelayMs)
                }
                launch {
                    registry.resume(sessionRepository.getSession(sessionId) ?: session)
                }
            }
        }
    }

    provide<GetCollectionSessionUseCase> {
        val sessionRepository = resolve<CollectionSessionRepository>()
        GetCollectionSessionUseCase { sessionId ->
            getCollectionSession(
                sessionId = sessionId,
                sessionRepository = sessionRepository
            )
        }
    }

    provide<ListCollectionSessionsUseCase> {
        val sessionRepository = resolve<CollectionSessionRepository>()
        ListCollectionSessionsUseCase { query ->
            listCollectionSessions(
                query = query,
                sessionRepository = sessionRepository
            )
        }
    }

    provide<ReconcileOrphanedSessionsUseCase> {
        val postgresRepo = resolve<PostgresCollectionSessionRepository>()
        val leaseRepository = resolve<ActiveSessionLeaseRepository>()
        ReconcileOrphanedSessionsUseCase { reason ->
            reconcileOrphanedSessions(
                fetchActiveSessions = postgresRepo::getActiveSessions,
                statusUpdater = postgresRepo,
                recordFailure = postgresRepo::recordSessionFailure,
                leaseRevoker = leaseRepository,
                pauseReason = reason
            )
        }
    }

    provide<GetCollectedItemsUseCase> {
        val selectScraper = resolve<UrlScraperSelector>()
        val collectedBookStorer = resolve<CollectedBookStorer>("scrap")

        GetCollectedItemsUseCase { urls ->
            getCollectedItemsFromUrls(
                selectScraper = selectScraper,
                collectedBookStorer = collectedBookStorer,
                urls = urls
            )
        }
    }

    provide<CollectionService> {
        CollectionService(
            getCollectedItemsUseCase = resolve(),
            startCollection = CheckedCollectionStart(start = resolve(), check = resolve()),
            pauseCollectionUseCase = resolve(),
            resumeCollectionUseCase = resolve(),
            getCollectionSessionUseCase = resolve(),
            listCollectionSessionsUseCase = resolve(),
        )
    }

    provide {
        CollectionHandler(collectionService = resolve())
    }
}


