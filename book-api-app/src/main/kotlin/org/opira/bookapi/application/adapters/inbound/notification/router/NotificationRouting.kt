package org.opira.bookapi.application.adapters.inbound.notification.router

import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import io.ktor.server.websocket.webSocket
import org.opira.bookapi.application.adapters.inbound.notification.handler.handleNotificationWebSocket
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegisterer
import org.opira.bookapi.application.adapters.websocket.NotificationSessionUnregisterer
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker

/**
 * Registers WebSocket endpoints for real-time notifications.
 */
fun Route.notificationRouting(
    registerer: NotificationSessionRegisterer,
    unregisterer: NotificationSessionUnregisterer,
    presenceTracker: UserPresenceTracker
) {
    authenticate("auth-jwt") {
        webSocket(
            path = "/notifications/stream",
            handler = handleNotificationWebSocket(
                registerer = registerer,
                unregisterer = unregisterer,
                presenceTracker = presenceTracker
            )
        )
    }
}
