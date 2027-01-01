package org.opira.user.application.usecase.notification

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CancellationException
import org.opira.user.application.ports.inbound.notification.NotifyUserUseCase
import org.opira.user.application.ports.inbound.notification.invoke
import org.opira.user.application.ports.outbound.notification.NotificationDeliveryPorts
import org.opira.user.application.ports.outbound.notification.NotificationIdGenerator
import org.opira.user.application.ports.outbound.notification.NotificationSaver
import org.opira.user.application.ports.outbound.notification.NotificationSettingsFetcher
import org.opira.user.application.ports.outbound.notification.NotificationStoragePorts
import org.opira.user.application.ports.outbound.notification.PushNotificationSender
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.opira.user.application.ports.outbound.notification.UserPresenceChecker
import org.opira.user.domain.core.NotificationDeliveryResult
import org.opira.user.domain.core.NotificationType
import org.opira.user.domain.core.UserNotification
import org.opira.user.domain.core.UserNotificationSettings

class NotifyUserUseCaseTest : BehaviorSpec({

    Given("the NotifyUserUseCase inbound port implementation") {
        val fixedId = "test-notif-123"
        val idGen = NotificationIdGenerator { fixedId }

        When("persistence fails") {
            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { true }
                override val realtime = RealtimeNotificationSender { true }
                override val push = PushNotificationSender { _, _, _ -> true }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver { false }
                override val settings = NotificationSettingsFetcher { null }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            val result = useCase(
                userId = "user-1",
                message = "Hello",
                type = NotificationType.INFO
            )

            Then("it should return a PersistenceFailed failure result") {
                result.shouldBeInstanceOf<NotificationDeliveryResult.Failure.PersistenceFailed>()
            }
        }

        When("user is online and real-time delivery succeeds") {
            var savedNotification: UserNotification? = null
            var realtimeReceived: UserNotification? = null
            var pushCalled = false

            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { true }
                override val realtime = RealtimeNotificationSender { notif ->
                    realtimeReceived = notif
                    true
                }
                override val push = PushNotificationSender { _, _, _ ->
                    pushCalled = true
                    true
                }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver { notif ->
                    savedNotification = notif
                    true
                }
                override val settings = NotificationSettingsFetcher { null }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            val result = useCase(
                userId = "user-online",
                message = "System update",
                type = NotificationType.SUCCESS,
                route = "/profile",
                targetId = "profile-1"
            )

            Then("it should persist and deliver via real-time, skipping push") {
                savedNotification?.id shouldBe fixedId
                savedNotification?.userId shouldBe "user-online"
                savedNotification?.text shouldBe "System update"
                savedNotification?.type shouldBe NotificationType.SUCCESS
                realtimeReceived?.id shouldBe fixedId
                pushCalled shouldBe false
                result shouldBe NotificationDeliveryResult.Success.Realtime
            }
        }

        When("user is offline and push notifications are enabled with token") {
            var pushDeliveredToUser: String? = null

            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { false }
                override val realtime = RealtimeNotificationSender { false }
                override val push = PushNotificationSender { uid, _, _ ->
                    pushDeliveredToUser = uid
                    true
                }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver { true }
                override val settings = NotificationSettingsFetcher { uid ->
                    UserNotificationSettings(userId = uid, fcmToken = "token-xyz", isPushEnabled = true)
                }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            val result = useCase(
                userId = "user-offline",
                message = "You have a new message"
            )

            Then("it should deliver via push notification") {
                pushDeliveredToUser shouldBe "user-offline"
                result shouldBe NotificationDeliveryResult.Success.Push
            }
        }

        When("user is offline and push notifications are disabled") {
            var pushCalled = false

            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { false }
                override val realtime = RealtimeNotificationSender { false }
                override val push = PushNotificationSender { _, _, _ ->
                    pushCalled = true
                    true
                }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver { true }
                override val settings = NotificationSettingsFetcher { uid ->
                    UserNotificationSettings(userId = uid, fcmToken = "token-xyz", isPushEnabled = false)
                }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            val result = useCase(
                userId = "user-push-disabled",
                message = "Quiet notification"
            )

            Then("it should persist only and skip push") {
                pushCalled shouldBe false
                result shouldBe NotificationDeliveryResult.Success.PersistedOnly
            }
        }

        When("user is online, but not on the instance that notifies them") {
            var pushDelivered = false

            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { true }
                override val realtime = RealtimeNotificationSender { false }
                override val push = PushNotificationSender { _, _, _ ->
                    pushDelivered = true
                    true
                }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver { true }
                override val settings = NotificationSettingsFetcher { uid ->
                    UserNotificationSettings(userId = uid, fcmToken = "token-xyz", isPushEnabled = true)
                }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            val result = useCase(
                userId = "user-elsewhere",
                message = "Shown by another instance"
            )

            Then("the other instance shows it, and no push is sent") {
                pushDelivered shouldBe false
                result shouldBe NotificationDeliveryResult.Success.Realtime
            }
        }

        When("a coroutine cancellation occurs in save port") {
            val deliveryPorts = object : NotificationDeliveryPorts {
                override val presence = UserPresenceChecker { true }
                override val realtime = RealtimeNotificationSender { true }
                override val push = PushNotificationSender { _, _, _ -> true }
            }
            val storagePorts = object : NotificationStoragePorts {
                override val save = NotificationSaver {
                    throw CancellationException("Coroutine was cancelled")
                }
                override val settings = NotificationSettingsFetcher { null }
                override val idGenerator = idGen
            }

            val useCase = NotifyUserUseCase { userId, message, type, route, targetId ->
                notifyUser(
                    delivery = deliveryPorts,
                    storage = storagePorts,
                    userId = userId,
                    message = message,
                    type = type,
                    route = route,
                    targetId = targetId
                )
            }

            Then("it must rethrow CancellationException without swallowing") {
                shouldThrow<CancellationException> {
                    useCase(
                        userId = "user-cancel",
                        message = "Never swallow cancellation"
                    )
                }
            }
        }
    }
})
