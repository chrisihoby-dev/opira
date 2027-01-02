package org.opira.user.domain.core

data class UserNotificationSettings(
    val userId: String,
    val fcmToken: String? = null,
    val isPushEnabled: Boolean = true,
    val platform: String = "android",
    val lastUpdated: Long? = null,
    val clearToken: Boolean = false
)

sealed interface NotificationSettingsResponse

data class NotificationSettingsSuccess(val settings: UserNotificationSettings) : NotificationSettingsResponse

data class NotificationSettingsError(
    val message: String,
    val source: NotificationErrorSource = NotificationErrorSource.DATABASE
) : NotificationSettingsResponse

enum class NotificationErrorSource { DATABASE, CONFLICT, INVALID_TOKEN, USER_NOT_FOUND, GENERIC }
