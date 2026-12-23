package org.opira.common.notifications

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.http.HttpMethod
import io.ktor.http.URLProtocol
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.opira.common.notifier.GlobalMessage

class NotificationClient(
    private val httpClient: HttpClient,
    private val notificationRepository: NotificationRepository,
    private val appScope: CoroutineScope,
    // The app scope runs on Main; the WebSocket loop runs here instead. A test can pass its own.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Whether the stream is opened over WSS: Ktor opens it over WS unless told, even when the API is HTTPS. */
    private val secure: Boolean = false,
) {
    private val logger = Logger.withTag("NotificationClient")
    private var job: Job? = null

    // Tracks the active state of the WebSocket connection.
    // Currently exposed for potential future UI use (e.g., showing an "Offline" indicator).
    val isConnected: StateFlow<Boolean> field = MutableStateFlow(false)

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val INITIAL_RETRY_DELAY_MS = 1000L
        private const val MAX_RETRY_DELAY_MS = 30000L

        // A quiet stream only carries the server's ping, one every 15 seconds. The client's own limit for a silent
        // connection is 15 seconds too, so it raced each ping and dropped a healthy stream. Three periods leave room for
        // a late or lost ping and still notice a dead connection.
        private const val STREAM_SILENCE_LIMIT_MS = 45_000L
    }

    fun connect() {
        if (job?.isActive == true) {
            logger.d { "Connection already active, ignoring connect request." }
            return
        }

        logger.i { "Initiating WebSocket connection process..." }

        job = appScope.launch(dispatcher) {
            var retryDelay = INITIAL_RETRY_DELAY_MS
            while (isActive) {
                catch({
                    // Use the default host/port from httpClient but change protocol to ws
                    httpClient.webSocket(
                        method = HttpMethod.Get,
                        path = "/notifications/stream",
                        request = {
                            if (secure) url.protocol = URLProtocol.WSS
                            timeout { socketTimeoutMillis = STREAM_SILENCE_LIMIT_MS }
                        }
                    ) {
                        logger.i { "WebSocket connected successfully." }
                        isConnected.value = true
                        retryDelay = INITIAL_RETRY_DELAY_MS

                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val text = frame.readText()
                                catch({
                                    val globalMessage = json.decodeFromString<GlobalMessage>(text)
                                    val notification = Notification(
                                        id = globalMessage.id.toString(),
                                        text = globalMessage.text,
                                        type = globalMessage.type
                                    )
                                    notificationRepository.addNotification(notification)
                                    logger.d { "Received and stored notification: ${notification.id}" }
                                }) { e ->
                                    logger.e(e) { "Failed to parse incoming notification: $text" }
                                }
                            }
                        }

                        // The loop ends without an exception when the server closes the stream or goes silent.
                        logger.w { "WebSocket stream ended without an error. Reconnecting in ${retryDelay}ms..." }
                    }
                }) { e ->
                    logger.w(e) { "WebSocket connection dropped or failed. Retrying in ${retryDelay}ms..." }
                }

                isConnected.value = false
                if (isActive) {
                    delay(retryDelay.milliseconds)
                    retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_DELAY_MS)
                }
            }
        }
    }

    fun disconnect() {
        logger.i { "Disconnecting WebSocket and clearing local notification history." }
        job?.cancel()
        job = null
        isConnected.value = false
        notificationRepository.clearAll()
    }
}
