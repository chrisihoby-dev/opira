package org.opira.bookapi.application.adapters.websocket

import io.ktor.server.websocket.DefaultWebSocketServerSession

/**
 * Functional interface for registering an active WebSocket session on the local node.
 */
fun interface NotificationSessionRegisterer {
    fun register(userId: String, session: DefaultWebSocketServerSession)
}
