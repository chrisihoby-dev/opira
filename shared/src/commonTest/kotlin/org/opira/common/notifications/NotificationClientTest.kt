package org.opira.common.notifications

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.websocket.WebSockets
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import org.opira.common.notifier.MessageType
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private val SETTLE_TIME = 300.milliseconds

private fun unreachableSocketClient() = HttpClient(MockEngine { error("offline") }) { install(WebSockets) }

class NotificationClientTest : BehaviorSpec({

    Given("a notification client whose server cannot be reached") {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repository = NotificationRepository(mockApiClient { jsonAnswer("[]") })
        val client = NotificationClient(unreachableSocketClient(), repository, appScope)
        repository.addNotification(Notification(id = "n1", text = "hello", type = MessageType.INFO))

        When("it connects and the connection fails") {
            client.connect()
            client.connect()
            delay(SETTLE_TIME)

            Then("it reports that it is not connected and keeps trying in the background without failing") {
                client.isConnected.value shouldBe false
            }
        }

        When("it disconnects") {
            client.disconnect()

            Then("the connection state is false and the locally held notifications are cleared") {
                client.isConnected.value shouldBe false
                repository.notifications.value.shouldBeEmpty()
                repository.unreadCount.value shouldBe 0
            }
        }

        When("it disconnects again without any connection") {
            repository.addNotification(Notification(id = "n2", text = "again", type = MessageType.INFO))
            client.disconnect()

            Then("the notifications are cleared once more") {
                repository.notifications.value.shouldBeEmpty()
            }
        }

        appScope.cancel()
    }
})
