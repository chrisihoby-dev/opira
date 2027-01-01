package org.opira.book.infrastructure.config

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.email
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.application.ports.inbound.auth.BootstrapAdminUseCase
import org.opira.user.domain.core.BootstrapAdminAlreadyExists
import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminResponse
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserEntity
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017

/**
 * The start of the API looks for its admin by email, then by username. Both searches take a text and give a user, so the
 * compiler accepts one in place of the other: only the real wiring, on a real database, tells them apart.
 */
class AdminStartupWiringTest : BehaviorSpec({

    val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(mongo))
    val mongoUrl = "mongodb://${mongo.host}:${mongo.getMappedPort(MONGO_PORT)}"
    val database = createMongoDatabase(mongoUrl, "books-db")

    /** What a start configured with [email] and [username] answers. An admin it does not find is created as `new-admin`. */
    suspend fun start(email: String, username: String): BootstrapAdminResponse {
        val answers = mutableListOf<BootstrapAdminResponse>()
        testApplication {
            environment { config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret) }
            application {
                dependencies.provide { database }
                configureContext(signupHandler = { newEmail, _, _, _ -> SignupSuccess("new-admin", newEmail) })
            }
            startApplication()
            val bootstrapAdmin: BootstrapAdminUseCase by application.dependencies
            answers += bootstrapAdmin(BootstrapAdminCommand(email = email, password = "Boss-Passw0rd!", username = username))
        }
        return answers.single()
    }

    Given("an admin who is already stored") {
        // An id that starts with "mock-" counts as having an account, so no auth server is asked.
        val boss = UserEntity(
            userId = "mock-boss", username = "boss", email = email("boss@example.org"), roles = listOf("admin", "user"),
        )
        MongoUserCommandRepository(database).saveUser(boss)

        When("a start is configured with their email and another username") {
            Then("it finds them by email") {
                start(email = "boss@example.org", username = "chief") shouldBe BootstrapAdminAlreadyExists(email("boss@example.org"))
            }
        }

        When("a start is configured with their email in other capitals, and another username") {
            Then("it finds them: no second admin is created") {
                start(email = "Boss@Example.org", username = "chief") shouldBe BootstrapAdminAlreadyExists(email("boss@example.org"))
            }
        }

        When("a start is configured with another email and their username") {
            Then("it finds them by username, and names the email they are stored under") {
                start(email = "chief@example.org", username = "boss") shouldBe BootstrapAdminAlreadyExists(email("boss@example.org"))
            }
        }
    }
})
