package org.opira.bookapi.application.adapters.inbound.notification.handler

import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import java.util.UUID.randomUUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegisterer
import org.opira.bookapi.application.adapters.websocket.NotificationSessionUnregisterer
import org.opira.common.utils.KtorWebSocketHandlerFn
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("NotificationHandler")
private const val HEARTBEAT_INTERVAL_MS = 10000L

/**
 * Handles the WebSocket connection for real-time notifications.
 */
fun handleNotificationWebSocket(
    registerer: NotificationSessionRegisterer,
    unregisterer: NotificationSessionUnregisterer,
    presenceTracker: UserPresenceTracker
): KtorWebSocketHandlerFn = {
    val principal = call.principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("sub")?.asString()

    userId?.let { id ->
        val connectionId = randomUUID().toString()
        logger.info("User $id connected to notification WebSocket (connectionId: $connectionId)")
        registerer.register(id, this)
        presenceTracker.markOnline(id, connectionId)

        val heartbeatJob = launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS.milliseconds)
                presenceTracker.updateHeartbeat(id, connectionId)
            }
        }

        try {
            incoming.consumeEach { frame ->
                if (frame is Frame.Text) {
                    val text = frame.readText()
                    logger.debug("Received message from user $id: $text")
                    presenceTracker.updateHeartbeat(id, connectionId)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.error("Error in notification WebSocket for user $id", e)
        } finally {
            heartbeatJob.cancel()
            logger.info("User $id disconnected from notification WebSocket (connectionId: $connectionId)")
            unregisterer.unregister(id, this)
            presenceTracker.markOffline(id, connectionId)
        }
    } ?: run {
        logger.warn("WebSocket connection attempt without valid JWT principal sub claim")
        close()
    }
}
