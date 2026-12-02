package org.opira.book.adapters.outbound.notifications

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.bookapi.application.adapters.outbound.notifications.FirebasePushNotificationAdapter
import org.opira.user.domain.core.NotificationType
import org.opira.user.domain.core.UserNotification
import org.opira.user.domain.core.UserNotificationSettings

class FirebasePushNotificationAdapterTest : BehaviorSpec({

    Given("a FirebasePushNotificationAdapter") {
        val sampleNotification = UserNotification(
            id = "notif-1",
            userId = "user-123",
            text = "Push payload message",
            type = NotificationType.INFO
        )

        When("Firebase Admin SDK is not initialized") {
            val adapter = FirebasePushNotificationAdapter(
                isFirebaseInitializedProvider = { false },
                firebaseMessagingSender = { "message-id-123" }
            )
            val settings = UserNotificationSettings(
                userId = "user-123",
                fcmToken = "valid-token",
                isPushEnabled = true
            )

            val result = adapter("user-123", sampleNotification, settings)

            Then("it should return false and skip sending") {
                result shouldBe false
            }
        }

        When("FCM token is null or empty in settings") {
            val adapter = FirebasePushNotificationAdapter(
                isFirebaseInitializedProvider = { true },
                firebaseMessagingSender = { "message-id-123" }
            )
            val settings = UserNotificationSettings(
                userId = "user-123",
                fcmToken = null,
                isPushEnabled = true
            )

            val result = adapter("user-123", sampleNotification, settings)

            Then("it should return false") {
                result shouldBe false
            }
        }

        When("FCM message is sent successfully") {
            var sentToken: String? = null
            val adapter = FirebasePushNotificationAdapter(
                isFirebaseInitializedProvider = { true },
                firebaseMessagingSender = { msg ->
                    sentToken = "valid-fcm-token"
                    "projects/test/messages/12345"
                }
            )
            val settings = UserNotificationSettings(
                userId = "user-123",
                fcmToken = "valid-fcm-token",
                isPushEnabled = true
            )

            val result = adapter("user-123", sampleNotification, settings)

            Then("it should return true and send through Firebase Messaging") {
                result shouldBe true
                sentToken shouldBe "valid-fcm-token"
            }
        }
    }
})
