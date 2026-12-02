package org.opira.user.application.usecase.notification

import co.touchlab.kermit.Logger
import kotlin.time.Clock.System.now
import kotlinx.coroutines.CancellationException
import org.opira.user.application.ports.outbound.notification.NotificationDeliveryPorts
import org.opira.user.application.ports.outbound.notification.NotificationStoragePorts
import org.opira.user.domain.core.NotificationDeliveryResult
import org.opira.user.domain.core.NotificationType
import org.opira.user.domain.core.UserNotification

private val logger = Logger.withTag("NotifyUser")
private const val NOTIFICATION_ID_RADIX = 36

fun generateDefaultNotificationId(): String {
    val timestampPart = now().toEpochMilliseconds().toString(NOTIFICATION_ID_RADIX)
    val randomPart = kotlin.random.Random.nextLong().toString(NOTIFICATION_ID_RADIX)
    return "$timestampPart-$randomPart"
}

/**
 * Pure domain orchestration for notifying a user in hexagonal architecture.
 *
 * Guaranteed steps:
 * 1. Generates a unique domain [UserNotification] entity via [NotificationStoragePorts.idGenerator].
 * 2. Persists the notification via [NotificationStoragePorts.save] (persistence-first guarantee).
 * 3. Checks presence via [NotificationDeliveryPorts.presence]. If online, attempts real-time delivery via [NotificationDeliveryPorts.realtime].
 * 4. If offline or real-time delivery fails, checks [NotificationStoragePorts.settings] and attempts [NotificationDeliveryPorts.push].
 * 5. Returns a structured [NotificationDeliveryResult].
 */
context(
    delivery: NotificationDeliveryPorts,
    storage: NotificationStoragePorts
)
suspend fun notifyUser(
    userId: String,
    message: String,
    type: NotificationType = NotificationType.INFO,
    route: String? = null,
    targetId: String? = null
): NotificationDeliveryResult {
    val notificationId = storage.idGenerator()
    val notification = UserNotification(
        id = notificationId,
        userId = userId,
        text = message,
        type = type,
        timestamp = now(),
        isRead = false,
        route = route,
        targetId = targetId
    )

    val isSaved = persistNotification(userId, notification, storage)
    if (!isSaved) {
        val errorMsg = "Failed to persist notification $notificationId for user $userId"
        logger.e { errorMsg }
        return NotificationDeliveryResult.Failure.PersistenceFailed(errorMsg)
    }

    return deliverNotification(userId, notification, delivery, storage)
}

private suspend fun persistNotification(
    userId: String,
    notification: UserNotification,
    storage: NotificationStoragePorts
): Boolean {
    logger.i { "Persisting notification ${notification.id} for user $userId" }
    return runCatching {
        storage.save(notification)
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Exception while saving notification ${notification.id} for user $userId" }
    }.getOrDefault(false)
}

private suspend fun deliverNotification(
    userId: String,
    notification: UserNotification,
    delivery: NotificationDeliveryPorts,
    storage: NotificationStoragePorts
): NotificationDeliveryResult.Success {
    val isOnline = runCatching {
        delivery.presence(userId)
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.w(e) { "Failed to verify presence for user $userId, assuming offline" }
    }.getOrDefault(false)

    return when {
        isOnline && tryRealtimeDelivery(userId, notification, delivery) -> {
            logger.i { "Delivered notification ${notification.id} to user $userId via real-time channel" }
            NotificationDeliveryResult.Success.Realtime
        }
        tryPushDelivery(userId, notification, delivery, storage) -> {
            logger.i { "Delivered notification ${notification.id} to user $userId via push notification" }
            NotificationDeliveryResult.Success.Push
        }
        else -> {
            logger.i { "Notification ${notification.id} saved for user $userId (persisted only, no active real-time/push delivery)" }
            NotificationDeliveryResult.Success.PersistedOnly
        }
    }
}

private suspend fun tryRealtimeDelivery(
    userId: String,
    notification: UserNotification,
    delivery: NotificationDeliveryPorts
): Boolean = runCatching {
    delivery.realtime(notification)
}.onFailure { e ->
    if (e is CancellationException) throw e
    logger.w(e) { "Failed real-time delivery for notification ${notification.id} to user $userId" }
}.getOrDefault(false)

private suspend fun tryPushDelivery(
    userId: String,
    notification: UserNotification,
    delivery: NotificationDeliveryPorts,
    storage: NotificationStoragePorts
): Boolean {
    val settings = runCatching {
        storage.settings(userId)
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.w(e) { "Failed to load notification settings for user $userId" }
    }.getOrNull()

    if (settings != null && settings.isPushEnabled && !settings.fcmToken.isNullOrBlank()) {
        logger.i { "Attempting push notification fallback for notification ${notification.id} to user $userId" }
        return runCatching {
            delivery.push(userId, notification, settings)
        }.onFailure { e ->
            if (e is CancellationException) throw e
            logger.w(e) { "Failed push notification fallback for user $userId" }
        }.getOrDefault(false)
    }

    return false
}
