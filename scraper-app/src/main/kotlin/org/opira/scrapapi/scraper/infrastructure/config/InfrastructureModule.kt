package org.opira.scrapapi.scraper.infrastructure.config

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import org.opira.common.extensions.installCrawlerHeaders
import io.ktor.client.plugins.logging.LogLevel.INFO
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.resources.Resources
import io.ktor.http.URLProtocol
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.di.DependencyRegistry
import io.ktor.server.plugins.di.resolve
import org.jetbrains.exposed.v1.jdbc.Database
import org.opira.common.config.apiJsonConfig
import org.opira.common.extensions.loginAndGetBearerToken
import org.opira.scrapapi.scraper.adapters.outbound.auth.GoTrueTokenRevocationChecker
import org.opira.scrapapi.scraper.application.ports.outbound.auth.RawTokenRevocationChecker
import io.github.jan.supabase.auth.Auth as SupabaseAuth
import io.ktor.client.plugins.auth.Auth as KtorAuth

internal const val REQUEST_TIMEOUT = 120_000L

/** The HTTP client shared by the adapters that read web pages (honest crawler headers). */
internal const val QUALIFIER_HTML_CLIENT = "html"

/**
 * The scraper's Supabase client, which logs in as its service user to call the book API.
 *
 * [supabaseUrl] is passed as configured: a bare host is a hosted project (HTTPS), a value with its scheme
 * (`http://gateway:8000`) is a self-hosted stack, which is plain HTTP inside Docker.
 */
internal fun createScraperSupabaseClient(supabaseUrl: String, supabaseKey: String): SupabaseClient =
    createSupabaseClient(supabaseUrl = supabaseUrl, supabaseKey = supabaseKey) {
        install(SupabaseAuth) {
            sessionManager = MemorySessionManager()
            autoLoadFromStorage = false
        }
    }

fun DependencyRegistry.infrastructureModule(config: AppConfig, closeWhenStopped: (AutoCloseable) -> Unit) {
    provide<SupabaseClient> {
        createScraperSupabaseClient(supabaseUrl = config.supabaseUrl, supabaseKey = config.supabaseKey)
            .also { closeWhenStopped(AutoCloseable(it.httpClient::close)) }
    }

    provide<HttpClient> {
        val supabase = resolve<SupabaseClient>()
        HttpClient(CIO) {
            install(ContentNegotiation) {
                json(apiJsonConfig)
            }
            install(Resources)
            install(HttpTimeout) {
                requestTimeoutMillis = REQUEST_TIMEOUT
                connectTimeoutMillis = REQUEST_TIMEOUT
                socketTimeoutMillis = REQUEST_TIMEOUT
            }
            install(Logging) {
                level = INFO
            }
            install(KtorAuth) {
                bearer {
                    loadTokens {
                        supabase.loginAndGetBearerToken(config.scraperMail, config.scraperPassword)
                    }
                    refreshTokens {
                        supabase.loginAndGetBearerToken(config.scraperMail, config.scraperPassword, forceRefresh = true)
                    }
                }
            }
            defaultRequest {
                host = config.webApiHost
                port = config.webApiPort.toInt()
                url { protocol = URLProtocol.HTTP }
            }
        }
    }

    provide<Database> {
        createPostgresDatabase(
            url = config.postgresUrl,
            user = config.postgresUser,
            password = config.postgresPassword,
            closeWhenStopped = closeWhenStopped
        )
    }

    // A client of its own: supabase-kt clears the calling client's session when GoTrue answers session_not_found.
    provide<RawTokenRevocationChecker> {
        val supabase = createScraperSupabaseClient(supabaseUrl = config.supabaseUrl, supabaseKey = config.supabaseKey)
        closeWhenStopped(AutoCloseable(supabase.httpClient::close))
        GoTrueTokenRevocationChecker(supabase)
    }

    provide<HttpClient>(QUALIFIER_HTML_CLIENT) {
        HttpClient(CIO) {
            installCrawlerHeaders("text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
            install(HttpTimeout) {
                requestTimeoutMillis = REQUEST_TIMEOUT
                connectTimeoutMillis = REQUEST_TIMEOUT
                socketTimeoutMillis = REQUEST_TIMEOUT
            }
            install(Logging) {
                level = INFO
            }
        }
    }
}
