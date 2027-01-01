package org.opira.book.adapters.websocket

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.opira.bookapi.application.adapters.websocket.NotificationSessionRegistry
import org.opira.user.domain.core.UserNotification

private const val RECONNECTIONS = 20_000

private fun notification(userId: String, text: String) = UserNotification(id = text, userId = userId, text = text)

class NotificationSessionRegistryTest : BehaviorSpec({

    Given("a NotificationSessionRegistry") {
        val registry = NotificationSessionRegistry()

        When("registering a session for a user") {
            val mockSession = mockk<DefaultWebSocketServerSession>(relaxed = true)
            registry.register("user-1", mockSession)

            val message = notification("user-1", "Hello Single")
            val result = registry.send(message)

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

            val message = notification("user-multi", "Hello Multi")

            Then("send should return true while both sessions are registered") {
                registry.send(message) shouldBe true
            }

            Then("unregistering one session should keep the user reachable via the remaining session") {
                registry.unregister("user-multi", session1)
                registry.send(message) shouldBe true

                registry.unregister("user-multi", session2)
                registry.send(message) shouldBe false
            }
        }

        When("broadcasting a message to a connected user") {
            val mockSession = mockk<DefaultWebSocketServerSession>(relaxed = true)
            registry.register("user-broadcast", mockSession)

            val message = notification("user-broadcast", "Hello Realtime")
            val result = registry.send(message)

            Then("it should return true indicating delivery to at least one socket") {
                result shouldBe true
            }

            registry.unregister("user-broadcast", mockSession)
        }

        When("a new connection of a user opens while their last one closes, many times") {
            val sessions = List(2) { mockk<DefaultWebSocketServerSession>(relaxed = true) }
            val message = notification("user-reconnecting", "Hello again")
            registry.register("user-reconnecting", sessions.first())
            val forgotten = (0 until RECONNECTIONS).count { turn ->
                val closing = sessions[turn % 2]
                val opening = sessions[(turn + 1) % 2]
                coroutineScope {
                    launch(Dispatchers.Default) { registry.unregister("user-reconnecting", closing) }
                    launch(Dispatchers.Default) { registry.register("user-reconnecting", opening) }
                }
                val reached = registry.send(message)
                registry.register("user-reconnecting", opening)
                !reached
            }

            Then("the new connection is never forgotten") {
                forgotten shouldBe 0
            }
        }

        When("broadcasting a message to an offline user") {
            val message = notification("user-offline", "Hello Offline")
            val result = registry.send(message)

            Then("it should return false") {
                result shouldBe false
            }
        }
    }
})
