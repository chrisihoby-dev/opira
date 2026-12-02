package org.opira.book.adapters.inbound.service

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Instant
import org.opira.bookapi.application.adapters.inbound.notification.service.NotificationHistoryService
import org.opira.common.notifications.Notification
import org.opira.common.notifier.MessageType
import org.opira.user.application.ports.outbound.notification.FetchUserNotificationsPort
import org.opira.user.application.ports.outbound.notification.MarkAllNotificationsReadPort
import org.opira.user.application.ports.outbound.notification.MarkNotificationReadPort
import org.opira.user.domain.core.NotificationType
import org.opira.user.domain.core.UserNotification

class NotificationHistoryServiceTest : BehaviorSpec({

    val instant = Instant.fromEpochSeconds(1_700_000_000)
    val stored = UserNotification(
        id = "n-1",
        userId = "user-1",
        text = "Book harvested",
        type = NotificationType.WARNING,
        timestamp = instant,
        isRead = true,
        route = "/books/1",
        targetId = "book-1"
    )

    Given("a history service over in-memory ports") {
        val fetchCalls = mutableListOf<Triple<String, Int, Int>>()
        val markCalls = mutableListOf<Pair<String, String>>()
        val markAllCalls = mutableListOf<String>()
        val service = NotificationHistoryService(
            fetchNotifications = FetchUserNotificationsPort { userId, page, pageSize ->
                fetchCalls += Triple(userId, page, pageSize)
                listOf(stored)
            },
            markNotificationRead = MarkNotificationReadPort { userId, notificationId ->
                markCalls += userId to notificationId
                notificationId == "n-1"
            },
            markAllNotificationsRead = MarkAllNotificationsReadPort { userId ->
                markAllCalls += userId
                userId == "user-1"
            }
        )

        When("listing a page of notifications") {
            val result = service.list("user-1", page = 2, pageSize = 5)

            Then("it forwards the paging arguments to the port") {
                fetchCalls.last() shouldBe Triple("user-1", 2, 5)
            }

            Then("it maps the domain notification to the transport model without the owner id") {
                result shouldBe listOf(
                    Notification(
                        id = "n-1",
                        text = "Book harvested",
                        type = MessageType.WARNING,
                        timestamp = instant,
                        isRead = true,
                        route = "/books/1",
                        targetId = "book-1"
                    )
                )
            }
        }

        When("marking one notification as read") {
            Then("it reports success for an existing notification and failure otherwise") {
                service.markAsRead("user-1", "n-1") shouldBe true
                service.markAsRead("user-1", "missing") shouldBe false
                markCalls shouldBe listOf("user-1" to "n-1", "user-1" to "missing")
            }
        }

        When("marking all notifications as read") {
            Then("it passes the caller through and returns the port's outcome") {
                service.markAllAsRead("user-1") shouldBe true
                service.markAllAsRead("user-2") shouldBe false
                markAllCalls shouldBe listOf("user-1", "user-2")
            }
        }
    }

    Given("every notification type the domain declares") {
        Then("each one maps to the transport type of the same name") {
            NotificationType.entries.forEach { domainType ->
                val service = NotificationHistoryService(
                    fetchNotifications = FetchUserNotificationsPort { _, _, _ ->
                        listOf(stored.copy(type = domainType))
                    },
                    markNotificationRead = MarkNotificationReadPort { _, _ -> true },
                    markAllNotificationsRead = MarkAllNotificationsReadPort { true }
                )
                service.list("user-1", 0, 10).single().type.name shouldBe domainType.name
            }
        }
    }
})
