package org.opira.bookapi.application.adapters.inbound.notification.service

import org.opira.bookapi.application.adapters.inbound.notification.service.mappers.toNotification
import org.opira.common.notifications.Notification
import org.opira.user.application.ports.outbound.notification.FetchUserNotificationsPort
import org.opira.user.application.ports.outbound.notification.MarkAllNotificationsReadPort
import org.opira.user.application.ports.outbound.notification.MarkNotificationReadPort

/**
 * Inbound facade for a user's notification history. Route handlers delegate here and never reach
 * a repository: the three operations are the atomic outbound ports bound at the DI root.
 */
class NotificationHistoryService(
    private val fetchNotifications: FetchUserNotificationsPort,
    private val markNotificationRead: MarkNotificationReadPort,
    private val markAllNotificationsRead: MarkAllNotificationsReadPort
) {

    /** Returns one page of [userId]'s notifications, newest first, in the transport representation. */
    suspend fun list(userId: String, page: Int, pageSize: Int): List<Notification> =
        fetchNotifications(userId, page, pageSize).map { it.toNotification() }

    /** Returns `true` when the notification existed for [userId] and was unread. */
    suspend fun markAsRead(userId: String, notificationId: String): Boolean =
        markNotificationRead(userId, notificationId)

    /** Returns `true` when the update was accepted. */
    suspend fun markAllAsRead(userId: String): Boolean = markAllNotificationsRead(userId)
}
