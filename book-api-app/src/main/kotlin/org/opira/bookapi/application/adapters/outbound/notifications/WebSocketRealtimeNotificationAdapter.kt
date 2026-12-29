package org.opira.bookapi.application.adapters.outbound.notifications

import org.opira.bookapi.application.adapters.websocket.WebSocketNotificationSender
import org.opira.common.notifier.GlobalMessage
import org.opira.common.notifier.MessageType
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.opira.user.domain.core.UserNotification

/**
 * Outbound adapter that delivers real-time notifications to users via WebSocket.
 */
class WebSocketRealtimeNotificationAdapter(
    private val sender: WebSocketNotificationSender
) : RealtimeNotificationSender {

    override suspend fun invoke(notification: UserNotification): Boolean {
        val globalMessage = GlobalMessage(
            text = notification.text,
            type = MessageType.valueOf(notification.type.name)
        )
        return sender.send(notification.userId, globalMessage)
    }
}
