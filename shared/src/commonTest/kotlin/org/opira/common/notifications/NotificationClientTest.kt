package org.opira.common.notifications

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.date.GMTDate
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.opira.common.module.searchApiJsonConfig
import org.opira.common.notifier.MessageType
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private val SETTLE_TIME = 300.milliseconds
private val REQUEST_WAIT = 5.seconds

// The app gives up on any request after 15 silent seconds (CommonModule), and the server pings the stream every 15 (HTTP.kt).
private const val APP_SOCKET_TIMEOUT_MS = 15_000L
private const val SERVER_PING_PERIOD_MS = 15_000L

private fun unreachableSocketClient() = HttpClient(MockEngine { error("offline") }) { install(WebSockets) }

private val MOMENT = Instant.parse("2026-03-10T09:08:07Z")

private fun notificationJson(id: String) = """{"id":"$id","text":"text $id","timestamp":"$MOMENT","route":"Account"}"""

/** The server's side of a notification stream that a mock engine opens. */
private class ServerStream {
    private val toPhone = Channel<Frame>(Channel.UNLIMITED)

    suspend fun send(text: String) = toPhone.send(Frame.Text(text))

    suspend fun open() = HttpResponseData(
        statusCode = HttpStatusCode.SwitchingProtocols,
        requestTime = GMTDate(),
        headers = headersOf(),
        version = HttpProtocolVersion.HTTP_1_1,
        body = Session(currentCoroutineContext() + Job(), toPhone),
        callContext = currentCoroutineContext() + Job(),
    )

    private class Session(override val coroutineContext: CoroutineContext, override val incoming: Channel<Frame>) : WebSocketSession {
        override var masking = false
        override var maxFrameSize = Long.MAX_VALUE
        override val outgoing = Channel<Frame>(Channel.UNLIMITED)
        override val extensions = emptyList<WebSocketExtension<*>>()
        override suspend fun flush() = Unit

        @Deprecated("Use cancel() instead.", level = DeprecationLevel.ERROR)
        override fun terminate() = Unit
    }
}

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

    Given("a user who missed a notification while the app was closed") {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val stream = ServerStream()
        val httpClient = HttpClient(
            MockEngine { request ->
                if (request.url.encodedPath == "/notifications/stream") stream.open() else jsonAnswer("[${notificationJson("missed")}]")
            }
        ) {
            install(WebSockets)
            install(HttpTimeout)
            install(Resources)
            install(ContentNegotiation) { json(searchApiJsonConfig) }
        }
        val repository = NotificationRepository(httpClient)
        val client = NotificationClient(httpClient, repository, appScope)

        When("the app connects") {
            client.connect()

            Then("the badge shows it, without opening the notifications") {
                withTimeout(REQUEST_WAIT) { repository.unreadCount.first { it == 1 } }
                repository.notifications.value.map { it.id } shouldContainExactly listOf("missed")
            }
        }

        When("one arrives live, twice") {
            withTimeout(REQUEST_WAIT) { repository.unreadCount.first { it == 1 } }
            repeat(2) { stream.send(notificationJson("live")) }
            stream.send(notificationJson("last"))
            withTimeout(REQUEST_WAIT) { repository.notifications.first { all -> all.any { it.id == "last" } } }

            Then("it is listed once, with the id, the time and the screen the server gave") {
                repository.notifications.value.map { it.id } shouldContainExactly listOf("last", "live", "missed")
                repository.unreadCount.value shouldBe 3
                repository.notifications.value.single { it.id == "live" } shouldBe
                    Notification(id = "live", text = "text live", timestamp = MOMENT, route = "Account")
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
