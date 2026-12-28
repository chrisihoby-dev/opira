package org.opira.user.application.ports.outbound.notification

import org.opira.user.domain.core.UserNotification
import org.opira.user.domain.core.UserNotificationSettings

/**
 * Outbound port for persisting a user notification to the data store.
 */
fun interface NotificationSaver {
    suspend operator fun invoke(notification: UserNotification): Boolean
}

/**
 * Outbound port for determining if a user has an active real-time connection across the cluster.
 */
fun interface UserPresenceChecker {
    suspend operator fun invoke(userId: String): Boolean
}

/**
 * Outbound port for delivering real-time notification frames over an active session (e.g. WebSocket).
 */
fun interface RealtimeNotificationSender {
    suspend operator fun invoke(notification: UserNotification): Boolean
}

/**
 * Outbound port for delivering background push notifications (e.g. FCM).
 */
fun interface PushNotificationSender {
    suspend operator fun invoke(
        userId: String,
        notification: UserNotification,
        settings: UserNotificationSettings
    ): Boolean
}

/**
 * Outbound port for generating unique notification identifiers.
 */
fun interface NotificationIdGenerator {
    operator fun invoke(): String
}

/**
 * Composite interface aggregating outbound ports responsible for delivering notifications
 * to external client devices (real-time WebSocket, push notification, presence check).
 */
interface NotificationDeliveryPorts {
    val presence: UserPresenceChecker
    val realtime: RealtimeNotificationSender
    val push: PushNotificationSender
}

/**
 * Composite interface aggregating outbound ports responsible for internal persistence,
 * user preferences, and identity generation.
 */
interface NotificationStoragePorts {
    val save: NotificationSaver
    val settings: NotificationSettingsFetcher
    val idGenerator: NotificationIdGenerator
}
