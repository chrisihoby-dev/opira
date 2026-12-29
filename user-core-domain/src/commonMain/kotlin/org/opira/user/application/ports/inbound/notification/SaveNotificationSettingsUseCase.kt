package org.opira.user.application.ports.inbound.notification

import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings

/**
 * Inbound port for saving or updating a user's notification settings (push token, push toggle).
 */
fun interface SaveNotificationSettingsUseCase {
    suspend operator fun invoke(settings: UserNotificationSettings): NotificationSettingsResponse
}
