package org.opira.user.application.ports.outbound.notification

import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.UserNotificationSettings


fun interface SaveNotificationSettingsPort {
    suspend operator fun invoke(settings: UserNotificationSettings): NotificationSettingsResponse
}

fun interface GetNotificationSettingsPort {
    suspend operator fun invoke(userId: String): UserNotificationSettings?
}
