package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.MongoClients
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.bson.Document
import org.opira.bookapi.application.adapters.outbound.persistence.MongoNotificationSettingsRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.user.application.ports.outbound.notification.NotificationSettingsSaver
import org.opira.user.application.ports.outbound.notification.PushTokenReleaser
import org.opira.user.application.usecase.notification.saveNotificationSettings
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.UserNotificationSettings
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val DATABASE = "push-token-owner"
private const val ROUNDS = 60

/** Holds the first [expected] callers until all of them are here; the later ones pass. */
private class MeetingPoint(private val expected: Int) {
    private val arrived = AtomicInteger()
    private val everyoneIsHere = CompletableDeferred<Unit>()

    suspend fun waitForTheOthers() {
        if (arrived.incrementAndGet() == expected) everyoneIsHere.complete(Unit)
        everyoneIsHere.await()
    }
}

class PushTokenOwnerTest : BehaviorSpec({

    val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(container))
    val mongoUrl = "mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}"
    val client = MongoClients.create(mongoUrl)
    val stored = client.getDatabase(DATABASE).getCollection("notification_settings")
    val repository = MongoNotificationSettingsRepository(createMongoDatabase(mongoUrl, DATABASE))

    afterSpec { client.close() }

    fun ownersOf(token: String): List<String> = stored.find(Document("fcmToken", token)).map { it.getString("userId") }.toList()

    /** One registration through the use case and the real store. [beforeSaving] runs between its two steps. */
    suspend fun register(userId: String, token: String?, beforeSaving: suspend () -> Unit = {}) = saveNotificationSettings(
        saveSettings = NotificationSettingsSaver { settings ->
            beforeSaving()
            repository.saveSettings(settings)
        },
        releasePushToken = PushTokenReleaser(repository::releasePushToken),
        settings = UserNotificationSettings(userId = userId, fcmToken = token),
    )

    Given("one phone, and two users who register it at the same moment") {
        When("each of them has released the token before the other one saves it") {
            val bothHaveReleased = MeetingPoint(expected = 2)
            val answers = withContext(Dispatchers.IO) {
                listOf("first", "second")
                    .map { user -> async { register(user, "met-phone") { bothHaveReleased.waitForTheOthers() } } }
                    .awaitAll()
            }

            Then("both are told that their settings are saved, and the phone belongs to one of them") {
                answers.forEach { it.shouldBeInstanceOf<NotificationSettingsSuccess>() }
                ownersOf("met-phone") shouldHaveSize 1
            }
        }

        When("they do so again and again, with nothing to hold them") {
            val sharedPhones = withContext(Dispatchers.IO) {
                (1..ROUNDS).filter { round ->
                    val start = MeetingPoint(expected = 2)
                    listOf("first", "second").map { user ->
                        async {
                            start.waitForTheOthers()
                            register(user, "phone-$round")
                        }
                    }.awaitAll()
                    ownersOf("phone-$round").size != 1
                }
            }

            Then("no phone ever belongs to both") { sharedPhones.shouldBeEmpty() }
        }
    }

    Given("a user whose phone is being registered by someone else") {
        When("that user changes the push toggle at the same moment, again and again") {
            val sharedPhones = withContext(Dispatchers.IO) {
                (1..ROUNDS).filter { round ->
                    register("leaves", "handed-over-$round")
                    val start = MeetingPoint(expected = 2)
                    listOf("leaves" to null, "arrives" to "handed-over-$round").map { (user, token) ->
                        async {
                            start.waitForTheOthers()
                            register(user, token)
                        }
                    }.awaitAll()
                    ownersOf("handed-over-$round") != listOf("arrives")
                }
            }

            Then("the change never takes the phone back") { sharedPhones shouldBe emptyList() }
        }
    }
})
