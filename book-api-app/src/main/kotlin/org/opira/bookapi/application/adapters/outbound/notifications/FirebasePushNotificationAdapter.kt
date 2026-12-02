package org.opira.bookapi.application.adapters.outbound.notifications

import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.Message
import kotlinx.coroutines.CancellationException
import org.opira.user.application.ports.outbound.notification.PushNotificationPort
import org.opira.user.domain.core.UserNotification
import org.opira.user.domain.core.UserNotificationSettings
import org.slf4j.LoggerFactory

private const val NOTIFICATION_CHANNEL_ID = "opira_notifications_channel"
private const val APP_NOTIFICATION_TITLE = "Opira"

/**
 * Outbound adapter that delivers background push notifications using Firebase Cloud Messaging (FCM).
 */
class FirebasePushNotificationAdapter(
    private val isFirebaseInitializedProvider: () -> Boolean = { FirebaseApp.getApps().isNotEmpty() },
    private val firebaseMessagingSender: (Message) -> String = { FirebaseMessaging.getInstance().send(it) }
) : PushNotificationPort {

    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun invoke(
        userId: String,
        notification: UserNotification,
        settings: UserNotificationSettings
    ): Boolean {
        if (!isFirebaseInitializedProvider()) {
            logger.warn("Firebase Admin SDK is not initialized. Skipping FCM fallback for user $userId.")
            return false
        }

        val token = settings.fcmToken
        if (token.isNullOrBlank()) {
            logger.warn("Cannot send push notification: No FCM token found for user $userId.")
            return false
        }

        return runCatching {
            val fcmMessage = Message.builder()
                .setToken(token)
                .setNotification(
                    com.google.firebase.messaging.Notification.builder()
                        .setTitle(APP_NOTIFICATION_TITLE)
                        .setBody(notification.text)
                        .build()
                )
                .setAndroidConfig(
                    AndroidConfig.builder()
                        .setNotification(
                            AndroidNotification.builder()
                                .setChannelId(NOTIFICATION_CHANNEL_ID)
                                .build()
                        )
                        .build()
                )
                .putData("notificationId", notification.id)
                .apply {
                    notification.route?.let { putData("route", it) }
                    notification.targetId?.let { putData("targetId", it) }
                }
                .build()

            val response = firebaseMessagingSender(fcmMessage)
            logger.info("Successfully sent FCM message for notification {}: {}", notification.id, response)
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to send FCM push notification to user $userId", e)
            false
        }
    }
}
