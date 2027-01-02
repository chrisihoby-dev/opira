package org.opira.user.application.usecase.notification

import org.opira.user.application.ports.outbound.notification.NotificationSettingsSaver
import org.opira.user.application.ports.outbound.notification.PushTokenReleaser
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

private const val SAVE_FAILED = "Database error occurred while saving settings."

/** Each time, someone else got the device between the two steps: two people at once need two, and a third is a margin. */
private const val SAVE_ATTEMPTS = 3

/**
 * Saves or updates a user's notification settings (push token, push toggle).
 *
 * A push token names one device and belongs to one user, the last to register it. It is taken away from the others
 * before it is saved: on a shared phone, the person who signs in must not receive the previous user's notifications.
 * If it cannot be taken away, nothing is saved.
 *
 * When two users register it at the same moment, the store refuses the second one. Both steps are then done again: that
 * user is the last to register it, so the device is theirs.
 */
context(
    saveSettings: NotificationSettingsSaver,
    releasePushToken: PushTokenReleaser
)
suspend fun saveNotificationSettings(settings: UserNotificationSettings): NotificationSettingsResponse =
    releaseThenSave(settings, attemptsLeft = SAVE_ATTEMPTS)

context(
    saveSettings: NotificationSettingsSaver,
    releasePushToken: PushTokenReleaser
)
private suspend fun releaseThenSave(settings: UserNotificationSettings, attemptsLeft: Int): NotificationSettingsResponse {
    (val userId, val fcmToken, val clearToken) = settings
    val registeredToken = fcmToken.takeUnless { clearToken }
    val belongsToThisUserOnly = registeredToken == null || releasePushToken(registeredToken, keptBy = userId)
    if (!belongsToThisUserOnly) return NotificationSettingsError(SAVE_FAILED, NotificationErrorSource.DATABASE)

    val response = saveSettings(settings)
    val someoneElseGotIt = response is NotificationSettingsError && response.source == NotificationErrorSource.CONFLICT
    return if (someoneElseGotIt && attemptsLeft > 1) releaseThenSave(settings, attemptsLeft - 1) else response
}
