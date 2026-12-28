package org.opira.user.application.ports.outbound.notification

import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

/**
 * Outbound port for saving a user's notification settings, one record per user.
 *
 * The stored push token is kept when [UserNotificationSettings.fcmToken] is null, so that a change of the push toggle
 * alone does not unregister the device. Only [UserNotificationSettings.clearToken] removes it.
 *
 * @return the settings as stored, or an error when the store failed
 */
fun interface SaveNotificationSettingsPort {
    suspend operator fun invoke(settings: UserNotificationSettings): NotificationSettingsResponse
}

/**
 * Outbound port for taking a push token away from every user except `keptBy`. Their other settings are kept.
 *
 * @return `true` when the store accepted the update, even if no other user had the token; `false` when it failed
 */
fun interface ReleasePushTokenPort {
    suspend operator fun invoke(token: String, keptBy: String): Boolean
}

fun interface GetNotificationSettingsPort {
    suspend operator fun invoke(userId: String): UserNotificationSettings?
}
