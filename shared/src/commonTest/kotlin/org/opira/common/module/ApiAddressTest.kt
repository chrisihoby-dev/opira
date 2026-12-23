package org.opira.common.module

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.get
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import org.opira.common.notifications.NotificationClient
import org.opira.common.notifications.NotificationRepository

private val REQUEST_WAIT = 5.seconds

/** A client set up for the API at [port], and the address of the first request it sends. */
private class RecordingClient(port: Int, https: Boolean) {
    val firstAddress = CompletableDeferred<String>()
    val http = HttpClient(
        MockEngine { request ->
            firstAddress.complete(request.url.toString())
            respondOk()
        }
    ) {
        sendToApi("api.example.org", port, https)
        install(WebSockets)
        install(HttpTimeout)
    }
}

class ApiAddressTest : BehaviorSpec({

    listOf(
        Triple(false, 8083, "http://api.example.org:8083" to "ws://api.example.org:8083"),
        Triple(true, 8443, "https://api.example.org:8443" to "wss://api.example.org:8443"),
        Triple(true, 443, "https://api.example.org" to "wss://api.example.org"),
    ).forEach { (https, port, addresses) ->
        val (requests, stream) = addresses

        Given("an app told that the API is on port $port, ${if (https) "with" else "without"} HTTPS") {
            When("it sends a request") {
                val client = RecordingClient(port, https)
                client.http.get("/search/books")

                Then("it goes to $requests") {
                    client.firstAddress.await() shouldBe "$requests/search/books"
                }
            }

            When("it opens the notification stream") {
                val client = RecordingClient(port, https)
                val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                NotificationClient(client.http, NotificationRepository(client.http), appScope, secure = https).connect()
                val opened = withTimeout(REQUEST_WAIT) { client.firstAddress.await() }
                appScope.cancel()

                Then("it goes to $stream") {
                    opened shouldBe "$stream/notifications/stream"
                }
            }
        }
    }
})
