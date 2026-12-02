package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.setBody
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.resolve
import io.opentelemetry.api.GlobalOpenTelemetry
import kotlinx.serialization.json.Json
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.domain.model.book.scraped.DataSource
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration
import org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.api.ApiCollectionStrategy
import org.opira.scrapapi.scraper.adapters.outbound.crossref.ResilientCrossrefApiBooksPageFetcher
import org.opira.scrapapi.scraper.adapters.outbound.google.ResilientGoogleApiBooksPageFetcher
import org.opira.common.extensions.CRAWLER_USER_AGENT
import org.opira.scrapapi.scraper.adapters.outbound.gutendex.ResilientGutendexApiBooksPageFetcher
import org.opira.scrapapi.scraper.adapters.outbound.shared.CollectedBookCollector
import org.opira.scrapapi.scraper.adapters.outbound.shared.CompositeApiBooksPageFetcher
import org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry.withSpan

/**
 * Gutendex answers cached queries at once and others in about 100 s (measured 2026-11-23: every page after the first,
 * with or without filters), sometimes with a 503 at that point. Wait past those 100 s rather than cut off an answer
 * that is on its way; a page that still fails pauses the session for a resume.
 */
private const val GUTENDEX_REQUEST_TIMEOUT_MS = 120_000L
private const val GUTENDEX_CONNECT_TIMEOUT_MS = 10_000L
private const val GUTENDEX_SOCKET_TIMEOUT_MS = 120_000L

/** Crossref answers a search in under a second (measured 2026-12-02). */
private const val CROSSREF_REQUEST_TIMEOUT_MS = 30_000L
private const val CROSSREF_CONNECT_TIMEOUT_MS = 10_000L
private const val CROSSREF_SOCKET_TIMEOUT_MS = 30_000L

private const val GOOGLE_BOOKS_REQUEST_TIMEOUT_MS = 5_000L
private const val GOOGLE_BOOKS_CONNECT_TIMEOUT_MS = 2_500L
private const val GOOGLE_BOOKS_SOCKET_TIMEOUT_MS = 5_000L

private const val QUALIFIER_API = "api"

fun DependencyRegistry.apiCollectionModule(config: AppConfig) {
    provide<CollectedBookStorer>(QUALIFIER_API) {
        CollectedBookCollector(authenticatedClient = resolve()) { dtos ->
            post(CollectedBooksIntegration(source = "API")) {
                contentType(ContentType.Application.Json)
                setBody(dtos)
            }.body()
        }
    }

    provide<ApiBooksPageFetcher> {
        val googleBooksHttpClient = HttpClient(CIO) {
            defaultRequest {
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, "Opira/1.0 (Ktor-CIO)")
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = GOOGLE_BOOKS_REQUEST_TIMEOUT_MS
                connectTimeoutMillis = GOOGLE_BOOKS_CONNECT_TIMEOUT_MS
                socketTimeoutMillis = GOOGLE_BOOKS_SOCKET_TIMEOUT_MS
            }
            install(Logging) {
                level = LogLevel.INFO
            }
            expectSuccess = false
        }
        val gutendexHttpClient = HttpClient(CIO) {
            defaultRequest {
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, CRAWLER_USER_AGENT)
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = GUTENDEX_REQUEST_TIMEOUT_MS
                connectTimeoutMillis = GUTENDEX_CONNECT_TIMEOUT_MS
                socketTimeoutMillis = GUTENDEX_SOCKET_TIMEOUT_MS
            }
            install(Logging) {
                level = LogLevel.INFO
            }
            expectSuccess = false
        }
        val crossrefHttpClient = HttpClient(CIO) {
            defaultRequest {
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, "Opira/1.0 (Ktor-CIO)")
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = CROSSREF_REQUEST_TIMEOUT_MS
                connectTimeoutMillis = CROSSREF_CONNECT_TIMEOUT_MS
                socketTimeoutMillis = CROSSREF_SOCKET_TIMEOUT_MS
            }
            install(Logging) {
                level = LogLevel.INFO
            }
            expectSuccess = false
        }
        val googleFetcher = ResilientGoogleApiBooksPageFetcher(
            url = config.googleBookApiUrl,
            apiKey = config.googleBookApiKey,
            httpClient = googleBooksHttpClient
        )
        val gutenbergFetcher = ResilientGutendexApiBooksPageFetcher(
            url = config.gutendexApiUrl,
            httpClient = gutendexHttpClient
        )
        val crossrefFetcher = ResilientCrossrefApiBooksPageFetcher(
            url = config.crossrefApiUrl,
            httpClient = crossrefHttpClient
        )

        CompositeApiBooksPageFetcher(
            fetchers = mapOf(
                DataSource.GOOGLE_BOOKS to googleFetcher,
                DataSource.GUTENBERG to gutenbergFetcher,
                DataSource.CROSSREF to crossrefFetcher
            )
        )
    }

    provide {
        val tracer = GlobalOpenTelemetry.get().getTracer("scraper-app")
        val sessionRepositoryRef = resolve<CollectionSessionRepository>()
        val queueRepositoryRef = resolve<CollectionQueueRepository>()
        val leaseRepositoryRef = resolve<ActiveSessionLeaseRepository>()
        val runtimeRecorderRef = resolve<SessionRuntimeRecorder>()
        val fetcherRef = resolve<ApiBooksPageFetcher>()
        val storerRef = resolve<CollectedBookStorer>(QUALIFIER_API)
        val observerRef = resolve<ApiIntegrationEngineObserver>()

        ApiCollectionStrategy(
            statePorts = object : ApiIntegrationStatePorts {
                override val sessionRepository = sessionRepositoryRef
                override val queueRepository = queueRepositoryRef
                override val leaseManager = leaseRepositoryRef
                override val runtimeRecorder = runtimeRecorderRef
            },
            executionPorts = object : ApiIntegrationExecutionPorts {
                override val fetcher = ApiBooksPageFetcher { query ->
                    tracer.withSpan("ApiBooksPageFetcher(Composite)") { fetcherRef(query) }
                }
                override val storer = CollectedBookStorer { collectedBooks ->
                    tracer.withSpan("CollectedBookStorer(API)") { storerRef(collectedBooks) }
                }
            },
            engineObserver = observerRef
        )
    }
}

