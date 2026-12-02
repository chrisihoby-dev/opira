package org.opira.user.domain.core

import kotlin.time.Clock.System.now
import kotlin.time.Instant

/**
 * Domain enumeration for notification severity / intent.
 */
enum class NotificationType {
    INFO,
    ERROR,
    SUCCESS,
    WARNING;

    companion object {
        fun fromString(value: String): NotificationType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: INFO
    }
}

/**
 * Domain entity representing a user notification in the core user domain.
 */
data class UserNotification(
    val id: String,
    val userId: String,
    val text: String,
    val type: NotificationType = NotificationType.INFO,
    val timestamp: Instant = now(),
    val isRead: Boolean = false,
    val route: String? = null,
    val targetId: String? = null
)

/**
 * Outcome of orchestrating a notification delivery across available channels.
 */
sealed interface NotificationDeliveryResult {
    sealed interface Success : NotificationDeliveryResult {
        data object Realtime : Success
        data object Push : Success
        data object PersistedOnly : Success
    }

    sealed interface Failure : NotificationDeliveryResult {
        val error: String
        data class PersistenceFailed(override val error: String) : Failure
        data class DeliveryFailed(override val error: String) : Failure
    }
}
