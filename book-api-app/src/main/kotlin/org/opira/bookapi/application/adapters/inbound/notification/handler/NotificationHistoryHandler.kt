package org.opira.bookapi.application.adapters.inbound.notification.handler

import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.notification.service.NotificationHistoryService
import org.opira.common.routes.UserRoute.GetNotifications
import org.opira.common.routes.UserRoute.MarkAllNotificationsAsRead
import org.opira.common.routes.UserRoute.MarkNotificationAsRead
import org.opira.common.utils.KtorTypedRequestHandlerFn

fun handleGetNotifications(service: NotificationHistoryService): KtorTypedRequestHandlerFn<GetNotifications> = { resource ->
    val principal = call.principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("sub")?.asString()

    if (userId == null) {
        call.respond(Unauthorized, "User ID not found in token")
    } else {
        val list = service.list(userId, resource.page, resource.size)
        call.respond(OK, list)
    }
}

fun handleMarkNotificationAsRead(service: NotificationHistoryService): KtorTypedRequestHandlerFn<MarkNotificationAsRead> = { resource ->
    val principal = call.principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("sub")?.asString()

    if (userId == null) {
        call.respond(Unauthorized, "User ID not found in token")
    } else {
        val success = service.markAsRead(userId, resource.notificationId)
        if (success) {
            call.respond(OK, "Notification marked as read")
        } else {
            call.respond(NotFound, "Notification not found or already read")
        }
    }
}

fun handleMarkAllNotificationsAsRead(service: NotificationHistoryService): KtorTypedRequestHandlerFn<MarkAllNotificationsAsRead> = {
    val principal = call.principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("sub")?.asString()

    if (userId == null) {
        call.respond(Unauthorized, "User ID not found in token")
    } else {
        val success = service.markAllAsRead(userId)
        if (success) {
            call.respond(OK, "All notifications marked as read")
        } else {
            call.respond(InternalServerError, "Failed to mark notifications as read")
        }
    }
}
