package org.opira.common.notifications

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.serialization.builtins.ListSerializer
import org.opira.common.module.searchApiJsonConfig
import org.opira.common.notifier.MessageType
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private val MOMENT = Instant.parse("2026-03-10T09:08:07Z")

private fun notification(id: String, isRead: Boolean = false) =
    Notification(id = id, text = "text $id", type = MessageType.INFO, timestamp = MOMENT, isRead = isRead)

private fun encode(list: List<Notification>): String =
    searchApiJsonConfig.encodeToString(ListSerializer(Notification.serializer()), list)

class NotificationRepositoryTest : BehaviorSpec({

    Given("an empty notification repository") {
        val repository = NotificationRepository(mockApiClient { jsonAnswer("[]") })

        When("an unread notification arrives") {
            repository.addNotification(notification("n1"))

            Then("it is listed and counted as unread") {
                repository.notifications.value.map { it.id } shouldContainExactly listOf("n1")
                repository.unreadCount.value shouldBe 1
            }
        }

        When("a second unread notification and the same first one arrive again") {
            repository.addNotification(notification("n2"))
            repository.addNotification(notification("n1"))

            Then("the newest comes first and the duplicate is ignored, without counting it twice") {
                repository.notifications.value.map { it.id } shouldContainExactly listOf("n2", "n1")
                repository.unreadCount.value shouldBe 2
            }
        }

        When("an already read notification arrives") {
            repository.addNotification(notification("n3", isRead = true))

            Then("it is listed but does not raise the unread count") {
                repository.notifications.value.map { it.id } shouldContainExactly listOf("n3", "n2", "n1")
                repository.unreadCount.value shouldBe 2
            }
        }

        When("everything is cleared") {
            repository.clearAll()

            Then("the list is empty and nothing is unread") {
                repository.notifications.value.shouldBeEmpty()
                repository.unreadCount.value shouldBe 0
            }
        }
    }

    Given("a history of two unread notifications and one read") {
        val history = listOf(notification("a"), notification("b"), notification("c", isRead = true))

        When("the history is fetched") {
            var captured: HttpRequestData? = null
            val repository = NotificationRepository(
                mockApiClient { request ->
                    captured = request
                    jsonAnswer(encode(history))
                }
            )
            val loaded = repository.fetchHistory()
            val request = captured

            Then("the notifications route is called") {
                request?.method shouldBe HttpMethod.Get
                request?.url?.encodedPath shouldBe "/users/notifications"
            }

            Then("the list is replaced and the unread count is recomputed") {
                loaded shouldBe true
                repository.notifications.value.map { it.id } shouldContainExactly listOf("a", "b", "c")
                repository.unreadCount.value shouldBe 2
            }
        }

        When("the history cannot be fetched after a notification was received") {
            val repository = NotificationRepository(mockApiClient { error("offline") })
            repository.addNotification(notification("kept"))
            val loaded = repository.fetchHistory()

            Then("the notifications already held are kept, and the caller knows that the history did not come") {
                loaded shouldBe false
                repository.notifications.value.map { it.id } shouldContainExactly listOf("kept")
                repository.unreadCount.value shouldBe 1
            }
        }

        When("the server answers the history with an error") {
            val repository = NotificationRepository(
                mockApiClient { jsonAnswer("""{"error":"down"}""", HttpStatusCode.InternalServerError) }
            )
            val loaded = repository.fetchHistory()

            Then("it is not taken for an empty history") {
                loaded shouldBe false
            }
        }

        When("one unread notification is marked as read") {
            val requests = mutableListOf<HttpRequestData>()
            val repository = NotificationRepository(
                mockApiClient { request ->
                    requests += request
                    if (request.method == HttpMethod.Get) jsonAnswer(encode(history)) else jsonAnswer("{}")
                }
            )
            repository.fetchHistory()
            repository.markAsRead("a")
            val put = requests.last()

            Then("it is read locally, the unread count drops and the backend is told") {
                repository.notifications.value.first { it.id == "a" }.isRead shouldBe true
                repository.unreadCount.value shouldBe 1
                put.method shouldBe HttpMethod.Put
                put.url.encodedPath shouldBe "/users/notifications/a/read"
            }
        }

        When("an already read notification and an unknown one are marked as read") {
            val repository = NotificationRepository(mockApiClient { request ->
                if (request.method == HttpMethod.Get) jsonAnswer(encode(history)) else jsonAnswer("{}")
            })
            repository.fetchHistory()
            repository.markAsRead("c")
            repository.markAsRead("missing")

            Then("the unread count does not change") {
                repository.unreadCount.value shouldBe 2
            }
        }

        When("the backend refuses to mark one as read") {
            val repository = NotificationRepository(
                mockApiClient { request ->
                    if (request.method == HttpMethod.Get) {
                        jsonAnswer(encode(history))
                    } else {
                        jsonAnswer("{}", HttpStatusCode.InternalServerError)
                    }
                }
            )
            repository.fetchHistory()
            repository.markAsRead("b")

            Then("the local state still shows it as read") {
                repository.notifications.value.first { it.id == "b" }.isRead shouldBe true
                repository.unreadCount.value shouldBe 1
            }
        }

        When("the screen asks for the history and marks everything as read at the same moment") {
            val historyRequested = CompletableDeferred<Unit>()
            val answerNow = CompletableDeferred<Unit>()
            val readOnServer = MutableStateFlow(false)
            val repository = NotificationRepository(
                mockApiClient { request ->
                    if (request.method == HttpMethod.Get) {
                        val answer = encode(history.map { it.copy(isRead = it.isRead || readOnServer.value) })
                        historyRequested.complete(Unit)
                        answerNow.await()
                        jsonAnswer(answer)
                    } else {
                        readOnServer.value = true
                        jsonAnswer("{}")
                    }
                }
            )
            coroutineScope {
                launch { repository.fetchHistory() }
                historyRequested.await()
                launch { repository.markAllAsRead() }
                yield()
                answerNow.complete(Unit)
            }

            Then("the badge does not come back with the answer, which was older") {
                readOnServer.value shouldBe true
                repository.unreadCount.value shouldBe 0
                repository.notifications.value.filterNot { it.isRead }.shouldBeEmpty()
            }
        }

        When("a notification arrives live while the history is on its way") {
            val historyRequested = CompletableDeferred<Unit>()
            val answerNow = CompletableDeferred<Unit>()
            val repository = NotificationRepository(
                mockApiClient {
                    historyRequested.complete(Unit)
                    answerNow.await()
                    jsonAnswer(encode(history))
                }
            )
            coroutineScope {
                launch { repository.fetchHistory() }
                historyRequested.await()
                launch { repository.addNotification(notification("live")) }
                yield()
                answerNow.complete(Unit)
            }

            Then("the history does not remove it") {
                repository.notifications.value.map { it.id } shouldContainExactly listOf("live", "a", "b", "c")
                repository.unreadCount.value shouldBe 3
            }
        }

        When("everything is marked as read") {
            val requests = mutableListOf<HttpRequestData>()
            val repository = NotificationRepository(
                mockApiClient { request ->
                    requests += request
                    if (request.method == HttpMethod.Get) jsonAnswer(encode(history)) else jsonAnswer("{}")
                }
            )
            repository.fetchHistory()
            repository.markAllAsRead()
            val put = requests.last()

            Then("all notifications are read, nothing is unread and the backend is told") {
                repository.notifications.value.all { it.isRead } shouldBe true
                repository.unreadCount.value shouldBe 0
                put.method shouldBe HttpMethod.Put
                put.url.encodedPath shouldBe "/users/notifications/read-all"
            }
        }

        When("the backend cannot be reached while marking everything as read") {
            val repository = NotificationRepository(
                mockApiClient { request ->
                    if (request.method == HttpMethod.Get) jsonAnswer(encode(history)) else error("offline")
                }
            )
            repository.fetchHistory()
            repository.markAllAsRead()

            Then("the local state is still updated") {
                repository.unreadCount.value shouldBe 0
            }
        }
    }
})
