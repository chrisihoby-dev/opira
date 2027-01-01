package org.opira.bookapi.application.adapters.websocket

import arrow.core.raise.catch
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.send
import org.opira.bookapi.application.adapters.notification.toNotification
import org.opira.common.config.apiJsonConfig
import org.opira.user.domain.core.UserNotification
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe registry managing node-local active WebSocket sessions for users.
 * Supports multiple concurrent socket connections per user (e.g. multi-tab / multi-device).
 * Implements [NotificationSessionRegisterer] and [NotificationSessionUnregisterer]; [send] serves the domain's
 * `RealtimeNotificationSender`.
 */
class NotificationSessionRegistry :
    NotificationSessionRegisterer,
    NotificationSessionUnregisterer {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val sessions = ConcurrentHashMap<String, MutableSet<DefaultWebSocketServerSession>>()

    override fun register(userId: String, session: DefaultWebSocketServerSession) {
        sessions.compute(userId) { _, open -> (open ?: ConcurrentHashMap.newKeySet()).apply { add(session) } }
        logger.debug(
            "Registered WebSocket session for user '{}'. Total active sessions for user: {}",
            userId,
            sessions[userId]?.size
        )
    }

    override fun unregister(userId: String, session: DefaultWebSocketServerSession) {
        // In one step, like register: otherwise a connection opened while the last one closes would be forgotten.
        sessions.computeIfPresent(userId) { _, open -> open.apply { remove(session) }.takeIf { it.isNotEmpty() } }
        logger.debug("Unregistered WebSocket session for user '{}'", userId)
    }

    /** Sends [notification] to every connection of its user that this instance holds, and answers whether one got it. */
    suspend fun send(notification: UserNotification): Boolean {
        val userId = notification.userId
        val activeUserSessions = sessions[userId]?.takeIf { it.isNotEmpty() } ?: return false

        val json = apiJsonConfig.encodeToString(notification.toNotification())
        var deliveredAny = false

        for (session in activeUserSessions) {
            val sent = catch({
                session.send(json)
                true
            }) { e ->
                logger.warn("Failed to send WebSocket frame to user $userId on an active session", e)
                false
            }
            if (sent) deliveredAny = true
        }

        return deliveredAny
    }
}
