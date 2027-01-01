package org.opira.book.adapters.outbound.persistence

import com.mongodb.MongoException
import com.mongodb.client.MongoClients
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.infrastructure.db.migrations._0002__CreateUserAndNotificationIndexes
import org.opira.bookapi.infrastructure.db.migrations._0010__LowercaseUserEmails
import org.opira.user.domain.core.UserEntity
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val DATABASE = "lowercase-user-emails"

class LowercaseUserEmailsTest : BehaviorSpec({

    val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(container))
    val mongoUrl = "mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}"
    val client = MongoClients.create(mongoUrl)
    val database = client.getDatabase(DATABASE)
    val users = database.getCollection("users")
    val migration = _0010__LowercaseUserEmails()

    fun emailsById(): Map<String, String> = users.find().associate { it.getString("authUserId") to it.getString("email") }

    afterSpec { client.close() }

    Given("users stored before emails were kept in lower case") {
        _0002__CreateUserAndNotificationIndexes().apply(database)
        // In this order: the two collisions come before a user who must still be changed after them.
        val before = mapOf(
            "lower" to "reader@example.com",
            "capitals" to "Jane.Doe@Example.com",
            "spaces" to " spaced@example.com ",
            "has-it" to "alex@example.com",
            "second" to "Alex@Example.com",
            "first-of-two" to "Sam@example.com",
            "second-of-two" to "SAM@example.com",
            "last" to "Zoe@example.com",
        )
        before.forEach { (userId, email) ->
            users.insertOne(
                Document("authUserId", userId).append("username", userId).append("email", email)
                    .append("emailVerified", true).append("roles", listOf("user"))
            )
        }
        val untouched = users.find(Document("authUserId", "lower")).first()

        When("the migration runs") {
            migration.apply(database)
            val after = emailsById()

            Then("every email is in lower case, but for one that another user already has") {
                after shouldBe mapOf(
                    "lower" to "reader@example.com",
                    "capitals" to "jane.doe@example.com",
                    "spaces" to "spaced@example.com",
                    "has-it" to "alex@example.com",
                    "second" to "Alex@Example.com",
                    "first-of-two" to "sam@example.com",
                    "second-of-two" to "SAM@example.com",
                    "last" to "zoe@example.com",
                )
            }

            Then("nothing else of a user changes") {
                users.find(Document("authUserId", "lower")).first() shouldBe untouched
                users.find(Document("authUserId", "capitals")).first()?.keys shouldBe untouched?.keys
            }
        }

        When("the user whose email was left as it is saves their profile") {
            val commands = MongoUserCommandRepository(createMongoDatabase(mongoUrl, DATABASE, runMigrations = false))
            val second = UserEntity(userId = "second", username = "second", email = email("alex@example.com"), roles = listOf("user"))
            commands.saveUser(second.copy(firstName = "Alex"))

            Then("it is saved, and the email still waits for a person to decide") {
                val saved = users.find(Document("authUserId", "second")).first()
                saved?.getString("firstName") shouldBe "Alex"
                saved?.getString("email") shouldBe "Alex@Example.com"
            }

            Then("they cannot take the email of someone else that way") {
                shouldThrow<MongoException> { commands.saveUser(second.copy(email = email("reader@example.com"))) }
                emailsById()["second"] shouldBe "Alex@Example.com"
            }
        }

        When("it runs again, or is rolled back") {
            val after = emailsById()
            migration.apply(database)
            migration.rollback()

            Then("nothing changes any more") { emailsById() shouldBe after }
        }
    }
})
