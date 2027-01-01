package org.opira.user.application.usecase.notification

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlin.time.Clock.System.now
import org.opira.user.application.ports.outbound.notification.NotificationDeliveryPorts
import org.opira.user.application.ports.outbound.notification.NotificationSaver
import org.opira.user.application.ports.outbound.notification.NotificationSettingsFetcher
import org.opira.user.application.ports.outbound.notification.NotificationStoragePorts
import org.opira.user.application.ports.outbound.notification.PushNotificationSender
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.opira.user.application.ports.outbound.notification.UserPresenceChecker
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
 * 3. Shows it live on the connections this instance holds, via [NotificationDeliveryPorts.realtime].
 * 4. Sends a push via [NotificationDeliveryPorts.push] only if the user allows it in [NotificationStoragePorts.settings] and is online
 *    nowhere. Someone connected to another instance ([NotificationDeliveryPorts.presence]) sees it there: live or push, never both.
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

    val isSaved = persistNotification(userId, notification, save = storage.save)
    if (!isSaved) {
        val errorMsg = "Failed to persist notification $notificationId for user $userId"
        logger.e { errorMsg }
        return NotificationDeliveryResult.Failure.PersistenceFailed(errorMsg)
    }

    return deliverNotification(userId, notification, loadSettings = storage.settings)
}

context(save: NotificationSaver)
private suspend fun persistNotification(
    userId: String,
    notification: UserNotification
): Boolean {
    logger.i { "Persisting notification ${notification.id} for user $userId" }
    return catch({
        save(notification)
    }) { e ->
        logger.e(e) { "Exception while saving notification ${notification.id} for user $userId" }
        false
    }
}

context(delivery: NotificationDeliveryPorts, loadSettings: NotificationSettingsFetcher)
private suspend fun deliverNotification(
    userId: String,
    notification: UserNotification
): NotificationDeliveryResult.Success {
    val isShownHere = tryRealtimeDelivery(userId, notification, sendRealtime = delivery.realtime)

    return when {
        isShownHere || isOnline(userId, checkPresence = delivery.presence) -> {
            logger.i { "Delivered notification ${notification.id} to user $userId via real-time channel" }
            NotificationDeliveryResult.Success.Realtime
        }
        tryPushDelivery(userId, notification, sendPush = delivery.push) -> {
            logger.i { "Delivered notification ${notification.id} to user $userId via push notification" }
            NotificationDeliveryResult.Success.Push
        }
        else -> {
            logger.i { "Notification ${notification.id} saved for user $userId (persisted only, no active real-time/push delivery)" }
            NotificationDeliveryResult.Success.PersistedOnly
        }
    }
}

context(checkPresence: UserPresenceChecker)
private suspend fun isOnline(userId: String): Boolean = catch({
    checkPresence(userId)
}) { e ->
    logger.w(e) { "Failed to verify presence for user $userId, assuming offline" }
    false
}

context(sendRealtime: RealtimeNotificationSender)
private suspend fun tryRealtimeDelivery(
    userId: String,
    notification: UserNotification
): Boolean = catch({
    sendRealtime(notification)
}) { e ->
    logger.w(e) { "Failed real-time delivery for notification ${notification.id} to user $userId" }
    false
}

context(loadSettings: NotificationSettingsFetcher, sendPush: PushNotificationSender)
private suspend fun tryPushDelivery(
    userId: String,
    notification: UserNotification
): Boolean {
    val settings = catch({
        loadSettings(userId)
    }) { e ->
        logger.w(e) { "Failed to load notification settings for user $userId" }
        null
    }

    if (settings != null && settings.isPushEnabled && !settings.fcmToken.isNullOrBlank()) {
        logger.i { "Attempting push notification fallback for notification ${notification.id} to user $userId" }
        return catch({
            sendPush(userId, notification, settings)
        }) { e ->
            logger.w(e) { "Failed push notification fallback for user $userId" }
            false
        }
    }

    return false
}
