package org.opira.common.adapters.outbound.user.dtos

import kotlinx.serialization.Serializable
import org.opira.user.domain.core.UserNotificationSettings

@Serializable
data class UpdateNotificationSettingsPayload(
    val fcmToken: String? = null,
    val isPushEnabled: Boolean = true,
    val platform: String = "android",
    val clearToken: Boolean = false
)

@Serializable
data class UserNotificationSettingsDto(
    val userId: String,
    val fcmToken: String? = null,
    val isPushEnabled: Boolean = true,
    val platform: String = "android",
    val lastUpdated: Long? = null,
    val clearToken: Boolean = false
)

fun UserNotificationSettingsDto.toDomain() = UserNotificationSettings(
    userId = userId,
    fcmToken = fcmToken,
    isPushEnabled = isPushEnabled,
    platform = platform,
    lastUpdated = lastUpdated,
    clearToken = clearToken
)

fun UserNotificationSettings.toDto() = UserNotificationSettingsDto(
    userId = userId,
    fcmToken = fcmToken,
    isPushEnabled = isPushEnabled,
    platform = platform,
    lastUpdated = lastUpdated,
    clearToken = clearToken
)
