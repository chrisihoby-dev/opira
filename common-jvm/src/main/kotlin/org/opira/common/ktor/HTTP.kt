package org.opira.common.ktor

import arrow.core.raise.catch
import io.ktor.http.HttpHeaders.Accept
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpHeaders.ContentType
import io.ktor.http.HttpMethod.Companion.Delete
import io.ktor.http.HttpMethod.Companion.Options
import io.ktor.http.HttpMethod.Companion.Patch
import io.ktor.http.HttpMethod.Companion.Post
import io.ktor.http.HttpMethod.Companion.Put
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.resources.Resources
import io.ktor.server.websocket.WebSockets
import java.net.URI
import org.opira.common.config.apiJsonConfig
import org.opira.common.ktor.plugins.SecurityHeaders

private const val PING_PERIOD_MILLIS = 15000L
private const val TIMEOUT_MILLIS = 30000L

/**
 * Installs common HTTP-related plugins for the Ktor [Application].
 *
 * What it configures:
 * - CORS: allows configured origins from APP_ALLOWED_ORIGINS / cors.allowedOrigins, or falls back to anyHost for local dev.
 * - SecurityHeaders: sets defense-in-depth headers (X-Content-Type-Options, X-Frame-Options, HSTS, Referrer-Policy).
 * - ContentNegotiation: registers Kotlinx Serialization `Json` configured by [apiJsonConfig]
 *   to handle request/response bodies.
 * - Resources: enables type-safe routing using `@Resource` classes from the shared module.
 * - WebSockets: sets ping/timeout parameters and JSON serialization converter.
 * - Unhandled errors: logged, and answered without their message ([hideUnhandledErrors]).
 */
fun Application.configureHTTPConf() {
    val rawAllowedOrigins = environment.config.propertyOrNull("cors.allowedOrigins")?.getString()
        ?: System.getenv("APP_ALLOWED_ORIGINS")

    install(CORS) {
        allowMethod(Options)
        allowMethod(Put)
        allowMethod(Post)
        allowMethod(Delete)
        allowMethod(Patch)
        allowHeader(Authorization)
        allowHeader(ContentType)
        allowHeader(Accept)
        allowHeadersPrefixed("X-")

        if (rawAllowedOrigins.isNullOrBlank() || rawAllowedOrigins == "*") {
            anyHost()
        } else {
            val origins = rawAllowedOrigins.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            origins.forEach { origin ->
                val uri = catch({ URI(origin) }) { null }
                if (uri != null && uri.host != null) {
                    val hostWithPort = if (uri.port > 0) "${uri.host}:${uri.port}" else uri.host
                    val scheme = uri.scheme ?: "http"
                    allowHost(hostWithPort, schemes = listOf(scheme))
                } else {
                    allowHost(origin, schemes = listOf("http", "https"))
                }
            }
        }
    }

    install(SecurityHeaders)

    hideUnhandledErrors()

    install(ContentNegotiation) {
        json(apiJsonConfig)
    }

    install(Resources)

    install(WebSockets) {
        pingPeriodMillis = PING_PERIOD_MILLIS
        timeoutMillis = TIMEOUT_MILLIS
        contentConverter = KotlinxWebsocketSerializationConverter(apiJsonConfig)
    }
}
