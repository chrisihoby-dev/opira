package org.opira.common.module

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.logging.LogLevel.ALL
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.http.URLProtocol
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import org.opira.common.types.BearerTokenBuilder

private const val REQUEST_TIMEOUT_MS = 15_000L
private const val CONNECT_TIMEOUT_MS = 10_000L
private const val SOCKET_TIMEOUT_MS = 15_000L

/**
 * Default backend port used by the Android emulator to reach the host machine
 * via `10.0.2.2`.
 */
actual fun provideHttpClient(
    needAuth: Boolean,
    apiHost: String,
    apiPort: Int,
    bearerTokenBuilder: BearerTokenBuilder
): HttpClient =
    HttpClient(provideHttpEngine()) {
        install(Resources)
        install(HttpTimeout) {
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
        defaultRequest {
            host = apiHost
            port = apiPort
            url { protocol = URLProtocol.HTTP }
        }
        install(ContentNegotiation) {
            json(searchApiJsonConfig)
            ignoreType<DefaultClientWebSocketSession>()
        }
        install(WebSockets)
        install(Logging) {
            level = ALL
        }
    }.apply {
        if (needAuth) {
            plugin(HttpSend).intercept { request ->
                val token = bearerTokenBuilder()?.accessToken
                if (token != null) {
                    request.headers.remove(HttpHeaders.Authorization)
                    request.headers.append(HttpHeaders.Authorization, "Bearer $token")
                }
                execute(request)
            }
        }
    }

actual fun provideHttpEngine(): HttpClientEngine = CIO.create()
