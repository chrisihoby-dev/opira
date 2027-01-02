package org.opira.user.application.ports.outbound.notification

import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

/**
 * Outbound port for saving a user's notification settings, one record per user.
 *
 * The stored push token is kept when [UserNotificationSettings.fcmToken] is null, so that a change of the push toggle
 * alone does not unregister the device. Only [UserNotificationSettings.clearToken] removes it.
 *
 * The store refuses a push token that another user has. The answer is then an error whose source is
 * [NotificationErrorSource.CONFLICT]: someone else registered the device since it was released.
 *
 * @return the settings as stored, or an error when the store refused them or failed
 */
fun interface NotificationSettingsSaver {
    suspend operator fun invoke(settings: UserNotificationSettings): NotificationSettingsResponse
}

/**
 * Outbound port for taking a push token away from every user except `keptBy`. Their other settings are kept.
 *
 * @return `true` when the store accepted the update, even if no other user had the token; `false` when it failed
 */
fun interface PushTokenReleaser {
    suspend operator fun invoke(token: String, keptBy: String): Boolean
}

fun interface NotificationSettingsFetcher {
    suspend operator fun invoke(userId: String): UserNotificationSettings?
}
