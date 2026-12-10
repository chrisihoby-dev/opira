package org.opira.book

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import co.touchlab.kermit.Logger
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.koin.core.context.GlobalContext
import org.opira.common.notifications.PushTokenManager

class OpiraFirebaseMessagingService : FirebaseMessagingService() {

    private val logger = Logger.withTag("FCMService")

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        logger.i { "Refreshed FCM token received: $token" }
        sendTokenToBackend(token)
    }

    private fun sendTokenToBackend(token: String) {
        // Use Koin's GlobalContext to get the shared PushTokenManager
        val pushTokenManager: PushTokenManager by GlobalContext.get().inject()
        pushTokenManager.registerToken(token, "android")
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        logger.i { "Received FCM message from: ${remoteMessage.from}" }

        val data = remoteMessage.data
        val notificationId = data["notificationId"]
        val route = data["route"]
        val targetId = data["targetId"]

        // Check if message contains a notification payload.
        remoteMessage.notification?.let {
            val title = it.title ?: "New Notification"
            val body = it.body.orEmpty()
            logger.d { "FCM Notification Payload: $title - $body" }
            sendLocalNotification(title, body, notificationId, route, targetId)
        }

        // Check if message contains a data payload.
        if (remoteMessage.data.isNotEmpty()) {
            logger.d { "FCM Data Payload: ${remoteMessage.data}" }
            // If we sent just data, we would handle building the UI here.
        }
    }

    private fun sendLocalNotification(
        title: String,
        messageBody: String,
        notificationId: String? = null,
        route: String? = null,
        targetId: String? = null
    ) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("notification_id", notificationId)
            putExtra("target_route", route)
            putExtra("target_id", targetId)
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = "opira_notifications_channel"
        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            // Use standard android icon for now; replace with actual drawable if needed
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(messageBody)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        // Since android Oreo notification channel is needed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Opira System Notifications",
                NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(channel)
        }

        notificationManager.notify(0, notificationBuilder.build())
    }
}
