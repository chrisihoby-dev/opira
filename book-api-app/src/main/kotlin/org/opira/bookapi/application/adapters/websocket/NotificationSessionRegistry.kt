package org.opira.bookapi.application.adapters.websocket

import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import org.opira.common.config.apiJsonConfig
import org.opira.common.notifier.GlobalMessage
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry managing node-local active WebSocket sessions for users.
 * Supports multiple concurrent socket connections per user (e.g. multi-tab / multi-device).
 * Implements [NotificationSessionRegisterer], [NotificationSessionUnregisterer], and [WebSocketNotificationSender].
 */
class NotificationSessionRegistry :
    NotificationSessionRegisterer,
    NotificationSessionUnregisterer,
    WebSocketNotificationSender {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val sessions = ConcurrentHashMap<String, MutableSet<DefaultWebSocketServerSession>>()

    override fun register(userId: String, session: DefaultWebSocketServerSession) {
        sessions.computeIfAbsent(userId) { ConcurrentHashMap.newKeySet() }.add(session)
        logger.debug(
            "Registered WebSocket session for user '{}'. Total active sessions for user: {}",
            userId,
            sessions[userId]?.size
        )
    }

    override fun unregister(userId: String, session: DefaultWebSocketServerSession) {
        val userSessions = sessions[userId] ?: return
        userSessions.remove(session)
        if (userSessions.isEmpty()) {
            sessions.remove(userId)
        }
        logger.debug("Unregistered WebSocket session for user '{}'", userId)
    }

    override suspend fun send(userId: String, message: GlobalMessage): Boolean {
        val activeUserSessions = sessions[userId]?.takeIf { it.isNotEmpty() } ?: return false

        val json = apiJsonConfig.encodeToString(message)
        var deliveredAny = false

        for (session in activeUserSessions) {
            val sent = runCatching {
                session.send(json)
                true
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                logger.warn("Failed to send WebSocket frame to user $userId on an active session", e)
                false
            }
            if (sent) deliveredAny = true
        }

        return deliveredAny
    }
}
