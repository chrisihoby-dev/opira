package org.opira.bookapi.application.adapters.websocket

import io.ktor.server.websocket.DefaultWebSocketServerSession

/**
 * Functional interface for unregistering an active WebSocket session on the local node.
 */
fun interface NotificationSessionUnregisterer {
    fun unregister(userId: String, session: DefaultWebSocketServerSession)
}
