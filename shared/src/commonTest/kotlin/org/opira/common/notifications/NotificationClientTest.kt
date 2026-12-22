package org.opira.common.notifications

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.websocket.WebSockets
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.opira.common.notifier.MessageType
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private val SETTLE_TIME = 300.milliseconds
private val REQUEST_WAIT = 5.seconds

// The app gives up on any request after 15 silent seconds (CommonModule), and the server pings the stream every 15 (HTTP.kt).
private const val APP_SOCKET_TIMEOUT_MS = 15_000L
private const val SERVER_PING_PERIOD_MS = 15_000L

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

    Given("an HTTP client that gives up on a silent connection as often as the server pings") {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val streamSilenceLimit = CompletableDeferred<Long?>()
        val httpClient = HttpClient(
            MockEngine { request ->
                streamSilenceLimit.complete(request.getCapabilityOrNull(HttpTimeoutCapability)?.socketTimeoutMillis)
                error("offline")
            }
        ) {
            install(WebSockets)
            install(HttpTimeout) { socketTimeoutMillis = APP_SOCKET_TIMEOUT_MS }
        }
        val client = NotificationClient(httpClient, NotificationRepository(mockApiClient { jsonAnswer("[]") }), appScope)

        When("the notification stream is opened") {
            client.connect()
            val limit = withTimeout(REQUEST_WAIT) { streamSilenceLimit.await() }

            Then("the stream waits longer than two pings, so a late or lost ping does not drop it") {
                limit.shouldNotBeNull() shouldBeGreaterThan 2 * SERVER_PING_PERIOD_MS
            }
        }

        appScope.cancel()
    }
})
