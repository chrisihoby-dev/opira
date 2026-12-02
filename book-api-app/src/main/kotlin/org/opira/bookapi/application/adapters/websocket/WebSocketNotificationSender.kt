package org.opira.bookapi.application.adapters.websocket

import org.opira.common.notifier.GlobalMessage

/**
 * Functional interface for sending real-time notification frames over active WebSocket sessions.
 */
fun interface WebSocketNotificationSender {
    suspend fun send(userId: String, message: GlobalMessage): Boolean
}
