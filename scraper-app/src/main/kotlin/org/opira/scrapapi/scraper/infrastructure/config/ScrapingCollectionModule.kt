package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.client.plugins.resources.post
import io.ktor.client.request.setBody
import io.ktor.client.call.body
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.DependencyResolver
import io.ktor.server.plugins.di.resolve
import io.opentelemetry.api.GlobalOpenTelemetry
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.UrlScraperSelector
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.toPauseMessage
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration
import org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.scraping.ScrapingCollectionStrategy
import org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape.BooksToScrapeCatalogHarvester
import org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape.createBooksToScrapeScopedUrlConverter
import org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape.createBooksToScrapeTargetCheck
import org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape.createBooksToScrapeUrlFinder
import org.opira.scrapapi.scraper.adapters.outbound.shared.CollectedBookCollector
import org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry.withSpan
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.CollectionTargetCheck
import org.slf4j.Logger
import org.slf4j.LoggerFactory

private val logger: Logger = LoggerFactory.getLogger("ScrapingCollectionModule")

private const val QUALIFIER_SCRAP = "scrap"
private const val QUALIFIER_BOOKS_TO_SCRAPE = "books-to-scrape"

fun DependencyRegistry.scrapingCollectionModule(config: AppConfig) {
    provide<CollectedBookStorer>(QUALIFIER_SCRAP) {
        CollectedBookCollector(authenticatedClient = resolve()) { dtos ->
            post(CollectedBooksIntegration(source = "SCRAP")) {
                contentType(ContentType.Application.Json)
                setBody(dtos)
            }.body()
        }
    }

    // Scraping given addresses (the "Retry Scrape" button) must use the scraper of each address's site: a page read
    // with another site's selectors gives a degraded record.
    provide<ScopedUrlToScrapedItemConverter>(QUALIFIER_BOOKS_TO_SCRAPE) {
        createBooksToScrapeScopedUrlConverter(httpClient = resolve(QUALIFIER_HTML_CLIENT))
    }

    provide<UrlScraperSelector> {
        val converters = mapOf(
            siteOf(config.booksToScrapeUrl) to resolve<ScopedUrlToScrapedItemConverter>(QUALIFIER_BOOKS_TO_SCRAPE),
        )
        UrlScraperSelector { url -> siteOf(url)?.let { converters[it] } }
    }

    provide<CollectionTargetCheck> {
        createBooksToScrapeTargetCheck(rootUrl = config.booksToScrapeUrl, httpClient = resolve(QUALIFIER_HTML_CLIENT))
    }

    provide<SearchCatalogHarvester>(QUALIFIER_BOOKS_TO_SCRAPE) {
        BooksToScrapeCatalogHarvester(
            rootUrl = config.booksToScrapeUrl,
            urlFinder = createBooksToScrapeUrlFinder(httpClient = resolve(QUALIFIER_HTML_CLIENT))
        )
    }

    provide(QUALIFIER_BOOKS_TO_SCRAPE) {
        scrapingStrategy(
            name = "BooksToScrape",
            harvester = resolve(QUALIFIER_BOOKS_TO_SCRAPE),
            urlConverter = resolve(QUALIFIER_BOOKS_TO_SCRAPE),
        )
    }
}

/**
 * The scraping strategy of one source. A harvest failure pauses the session with the error as its reason, since every
 * source can resume its harvest. The pause is one conditional update: a status set elsewhere since the harvest began
 * (failed by another worker's recovery, completed, paused by an admin) is kept, and the observer hears of the pause
 * only if it happened.
 */
private suspend fun DependencyResolver.scrapingStrategy(
    name: String,
    harvester: SearchCatalogHarvester,
    urlConverter: ScopedUrlToScrapedItemConverter,
): ScrapingCollectionStrategy {
    val tracer = GlobalOpenTelemetry.get().getTracer("scraper-app")
    val sessionRepository = resolve<CollectionSessionRepository>()
    val scrapingObserver = resolve<ScrapingEngineObserver>()
    val harvestFailureHandler = HarvestingFailureHandler { sessionId, error ->
        val pauseMessage = error.toPauseMessage("Harvesting interrupted by error")
        if (sessionRepository.compareAndPause(sessionId, expectedAnyOf = PAUSABLE_STATUSES, pauseReason = pauseMessage)) {
            scrapingObserver.onSessionPaused(sessionId)
        } else {
            logger.warn("Session {} is gone or no longer pausable; not pausing. Reason: {}", sessionId, pauseMessage)
        }
    }
    val queueRepo = resolve<CollectionQueueRepository>()
    val leaseRepo = resolve<ActiveSessionLeaseRepository>()
    val runtimeRecorderRef = resolve<SessionRuntimeRecorder>()
    val bookStorerRef = resolve<CollectedBookStorer>(QUALIFIER_SCRAP)

    return ScrapingCollectionStrategy(
        statePorts = object : ScrapingStatePorts {
            override val sessionRepository = sessionRepository
            override val queueRepository = queueRepo
            override val leaseManager = leaseRepo
            override val runtimeRecorder = runtimeRecorderRef
        },
        executionPorts = object : ScrapingExecutionPorts {
            override val catalogHarvester = SearchCatalogHarvester { session, block ->
                tracer.withSpan("SearchCatalogHarvester($name)") { harvester(session, block) }
            }
            override val converter = ScopedUrlToScrapedItemConverter { scrapItemsInfoFn ->
                tracer.withSpan("ScopedUrlToScrapedItemConverter($name)") { urlConverter(scrapItemsInfoFn) }
            }
            override val bookStorer = CollectedBookStorer { collectedBooks ->
                tracer.withSpan("CollectedBookStorer($name)") { bookStorerRef(collectedBooks) }
            }
            override val failureHandler = harvestFailureHandler
        },
        engineObserver = scrapingObserver,
    )
}
