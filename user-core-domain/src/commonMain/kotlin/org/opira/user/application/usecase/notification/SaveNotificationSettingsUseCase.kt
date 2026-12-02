package org.opira.user.application.usecase.notification

import org.opira.user.application.ports.outbound.notification.SaveNotificationSettingsPort
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

/**
 * Use case for saving or updating a user's notification settings (FCM token, push toggle).
 */
class SaveNotificationSettingsUseCase(
    private val saveNotificationSettingsPort: SaveNotificationSettingsPort
) {
    suspend fun execute(settings: UserNotificationSettings): NotificationSettingsResponse {
        return saveNotificationSettingsPort(settings)
    }
}
