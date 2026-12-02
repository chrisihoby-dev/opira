package org.opira.common.notifications

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.client.plugins.resources.put
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.opira.common.routes.UserRoute.GetNotifications
import org.opira.common.routes.UserRoute.MarkNotificationAsRead
import org.opira.common.routes.UserRoute.MarkAllNotificationsAsRead

class NotificationRepository(
    private val httpClient: HttpClient
) {
    val notifications: StateFlow<List<Notification>> field = MutableStateFlow(emptyList())
    val unreadCount: StateFlow<Int> field = MutableStateFlow(0)

    fun addNotification(notification: Notification) {
        var added = false
        notifications.update { current ->
            if (current.any { it.id == notification.id }) {
                current
            } else {
                added = true
                listOf(notification) + current
            }
        }
        if (added && !notification.isRead) {
            unreadCount.update { it + 1 }
        }
    }

    suspend fun fetchHistory() {
        runCatching {
            val list = httpClient.get(GetNotifications()).body<List<Notification>>()
            notifications.value = list
            unreadCount.value = list.count { !it.isRead }
        }.onFailure {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) { "Failed to fetch notification history" }
        }
    }

    suspend fun markAsRead(notificationId: String) {
        var foundUnread = false
        notifications.update { current ->
            current.map {
                if (it.id == notificationId) {
                    if (!it.isRead) {
                        foundUnread = true
                    }
                    it.copy(isRead = true)
                } else {
                    it
                }
            }
        }
        if (foundUnread) {
            unreadCount.update { (it - 1).coerceAtLeast(0) }
        }

        runCatching {
            httpClient.put(MarkNotificationAsRead(notificationId = notificationId))
        }.onFailure {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) {
                "Failed to mark notification $notificationId as read on backend"
            }
        }
    }

    suspend fun markAllAsRead() {
        notifications.update { current ->
            current.map { it.copy(isRead = true) }
        }
        unreadCount.value = 0

        runCatching {
            httpClient.put(MarkAllNotificationsAsRead())
        }.onFailure {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) { "Failed to mark all notifications as read on backend" }
        }
    }

    fun clearAll() {
        notifications.value = emptyList()
        unreadCount.value = 0
    }
}
