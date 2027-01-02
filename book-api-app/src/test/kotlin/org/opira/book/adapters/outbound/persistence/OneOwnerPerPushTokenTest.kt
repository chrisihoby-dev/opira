package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.MongoClients
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import java.util.Date
import org.bson.Document
import org.opira.bookapi.infrastructure.db.migrations.PUSH_TOKEN_INDEX
import org.opira.bookapi.infrastructure.db.migrations._0011__OneOwnerPerPushToken
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017

class OneOwnerPerPushTokenTest : BehaviorSpec({

    val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(container))
    val client = MongoClients.create("mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}")
    val database = client.getDatabase("one-owner-per-push-token")
    val settings = database.getCollection("notification_settings")
    val migration = _0011__OneOwnerPerPushToken()

    fun tokens(): Map<String, String?> = settings.find().associate { it.getString("userId") to it.getString("fcmToken") }
    fun indexes(): List<String> = settings.listIndexes().map { it.getString("name") }.toList()

    afterSpec { client.close() }

    Given("settings stored before a push token had one owner only") {
        fun store(user: String, token: String?, savedAt: Long) = settings.insertOne(
            Document("userId", user).append("fcmToken", token).append("isPushEnabled", true).append("lastUpdated", Date(savedAt))
        )
        store("latest", "shared", savedAt = 3_000)
        store("earliest", "shared", savedAt = 1_000)
        store("between", "shared", savedAt = 2_000)
        store("alone", "own", savedAt = 500)
        store("signed-out", null, savedAt = 4_000)
        store("signed-out-too", null, savedAt = 5_000)

        When("the migration runs") {
            migration.apply(database)
            val after = tokens()

            Then("a shared token stays with the user who saved it last, and the others keep what they have") {
                after shouldBe mapOf(
                    "latest" to "shared",
                    "earliest" to null,
                    "between" to null,
                    "alone" to "own",
                    "signed-out" to null,
                    "signed-out-too" to null,
                )
                settings.find(Document("isPushEnabled", true)).count() shouldBe after.size
                indexes() shouldContain PUSH_TOKEN_INDEX
            }
        }

        When("it runs again, then is rolled back") {
            val before = tokens()
            migration.apply(database)
            val again = tokens()
            migration.rollback(database)

            Then("nothing more changes, and the index is gone") {
                again shouldBe before
                tokens() shouldBe before
                indexes() shouldNotContain PUSH_TOKEN_INDEX
            }
        }
    }
})
