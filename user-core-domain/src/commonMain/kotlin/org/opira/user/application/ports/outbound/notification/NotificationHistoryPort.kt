package org.opira.user.application.ports.outbound.notification

import org.opira.user.domain.core.UserNotification

/**
 * Outbound port for reading one page of a user's notifications, newest first.
 *
 * @param page zero-based page index
 * @param pageSize maximum number of notifications in the page
 * @return the page's notifications; empty when there are none or the store failed (failures are logged by the adapter)
 */
fun interface FetchUserNotificationsPort {
    suspend operator fun invoke(userId: String, page: Int, pageSize: Int): List<UserNotification>
}

/**
 * Outbound port for marking one notification of a user as read.
 *
 * @return `true` when a notification was changed; `false` when it does not exist for this user,
 *   was already read, or the store failed
 */
fun interface MarkNotificationReadPort {
    suspend operator fun invoke(userId: String, notificationId: String): Boolean
}

/**
 * Outbound port for marking every notification of a user as read.
 *
 * @return `true` when the store accepted the update; `false` when it failed
 */
fun interface MarkAllNotificationsReadPort {
    suspend operator fun invoke(userId: String): Boolean
}
