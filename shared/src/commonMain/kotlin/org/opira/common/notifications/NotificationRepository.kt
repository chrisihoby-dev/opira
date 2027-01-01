package org.opira.common.notifications

import arrow.core.raise.catch
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.client.plugins.resources.put
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opira.common.routes.UserRoute.GetNotifications
import org.opira.common.routes.UserRoute.MarkNotificationAsRead
import org.opira.common.routes.UserRoute.MarkAllNotificationsAsRead

/**
 * The notifications the app shows. They change for four reasons: one arrives live, the history is loaded, and one or all are
 * read. These go **one at a time**: a history requested before the others is older than they are, and would undo them.
 */
class NotificationRepository(
    private val httpClient: HttpClient
) {
    private val oneAtATime = Mutex()

    val notifications: StateFlow<List<Notification>> field = MutableStateFlow(emptyList())
    val unreadCount: StateFlow<Int> field = MutableStateFlow(0)

    suspend fun addNotification(notification: Notification) = oneAtATime.withLock {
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

    /** Replaces the list with the server's. Answers `false`, and keeps the list as it is, when the server gave none. */
    suspend fun fetchHistory(): Boolean = oneAtATime.withLock {
        catch({
            val list = httpClient.get(GetNotifications()).body<List<Notification>>()
            notifications.value = list
            unreadCount.value = list.count { !it.isRead }
            true
        }) {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) { "Failed to fetch notification history" }
            false
        }
    }

    suspend fun markAsRead(notificationId: String) = oneAtATime.withLock {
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

        catch<Unit>({
            httpClient.put(MarkNotificationAsRead(notificationId = notificationId))
        }) {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) {
                "Failed to mark notification $notificationId as read on backend"
            }
        }
    }

    suspend fun markAllAsRead() = oneAtATime.withLock {
        notifications.update { current ->
            current.map { it.copy(isRead = true) }
        }
        unreadCount.value = 0

        catch<Unit>({
            httpClient.put(MarkAllNotificationsAsRead())
        }) {
            co.touchlab.kermit.Logger.withTag("NotificationRepo").e(it) { "Failed to mark all notifications as read on backend" }
        }
    }

    fun clearAll() {
        notifications.value = emptyList()
        unreadCount.value = 0
    }
}
