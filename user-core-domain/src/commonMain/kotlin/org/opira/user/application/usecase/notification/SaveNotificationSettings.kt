package org.opira.user.application.usecase.notification

import org.opira.user.application.ports.outbound.notification.ReleasePushTokenPort
import org.opira.user.application.ports.outbound.notification.SaveNotificationSettingsPort
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

private const val SAVE_FAILED = "Database error occurred while saving settings."

/**
 * Saves or updates a user's notification settings (push token, push toggle).
 *
 * A push token names one device and belongs to one user, the last to register it. It is taken away from the others
 * before it is saved: on a shared phone, the person who signs in must not receive the previous user's notifications.
 * If it cannot be taken away, nothing is saved.
 */
context(
    saveSettings: SaveNotificationSettingsPort,
    releasePushToken: ReleasePushTokenPort
)
suspend fun saveNotificationSettings(settings: UserNotificationSettings): NotificationSettingsResponse {
    (val userId, val fcmToken, val clearToken) = settings
    val registeredToken = fcmToken.takeUnless { clearToken }
    val belongsToThisUserOnly = registeredToken == null || releasePushToken(registeredToken, keptBy = userId)

    return if (belongsToThisUserOnly) {
        saveSettings(settings)
    } else {
        NotificationSettingsError(SAVE_FAILED, NotificationErrorSource.DATABASE)
    }
}
