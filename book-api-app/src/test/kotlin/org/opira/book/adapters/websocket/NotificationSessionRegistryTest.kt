package org.opira.book.adapters.websocket

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.mockk.mockk
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegistry
import org.opira.common.notifier.GlobalMessage
import org.opira.common.notifier.MessageType

class NotificationSessionRegistryTest : BehaviorSpec({

    Given("a NotificationSessionRegistry") {
        val registry = NotificationSessionRegistry()

        When("registering a session for a user") {
            val mockSession = mockk<DefaultWebSocketServerSession>(relaxed = true)
            registry.register("user-1", mockSession)

            val message = GlobalMessage(text = "Hello Single", type = MessageType.INFO)
            val result = registry.send("user-1", message)

            Then("send should deliver to the session and return true") {
                result shouldBe true
            }

            registry.unregister("user-1", mockSession)
        }

        When("registering multiple sessions for the same user (multi-tab / multi-device)") {
            val session1 = mockk<DefaultWebSocketServerSession>(relaxed = true)
            val session2 = mockk<DefaultWebSocketServerSession>(relaxed = true)

            registry.register("user-multi", session1)
            registry.register("user-multi", session2)

            val message = GlobalMessage(text = "Hello Multi", type = MessageType.INFO)

            Then("send should return true while both sessions are registered") {
                registry.send("user-multi", message) shouldBe true
            }

            Then("unregistering one session should keep the user reachable via the remaining session") {
                registry.unregister("user-multi", session1)
                registry.send("user-multi", message) shouldBe true

                registry.unregister("user-multi", session2)
                registry.send("user-multi", message) shouldBe false
            }
        }

        When("broadcasting a message to a connected user") {
            val mockSession = mockk<DefaultWebSocketServerSession>(relaxed = true)
            registry.register("user-broadcast", mockSession)

            val message = GlobalMessage(text = "Hello Realtime", type = MessageType.SUCCESS)
            val result = registry.send("user-broadcast", message)

            Then("it should return true indicating delivery to at least one socket") {
                result shouldBe true
            }

            registry.unregister("user-broadcast", mockSession)
        }

        When("broadcasting a message to an offline user") {
            val message = GlobalMessage(text = "Hello Offline", type = MessageType.INFO)
            val result = registry.send("user-offline", message)

            Then("it should return false") {
                result shouldBe false
            }
        }
    }
})
