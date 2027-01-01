package org.opira.book.infrastructure.config

import com.mongodb.client.MongoClients
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017

/** The name the book API gives to MongoDB here, to count its connections and not those of the test. */
private const val SERVICE = "stopped-service"

private val CLOSING_WAIT = 5.seconds

class ClosedAtStopTest : BehaviorSpec({

    val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(mongo))
    val mongoUrl = "mongodb://${mongo.host}:${mongo.getMappedPort(MONGO_PORT)}"
    val observer = MongoClients.create(mongoUrl)
    afterSpec { observer.close() }

    fun openConnections(): Int = observer.getDatabase("admin")
        .aggregate(listOf(Document("\$currentOp", Document("allUsers", true).append("idleConnections", true))))
        .count { it.getString("appName") == SERVICE }

    Given("the book API, connected to its database") {
        val whileRunning = mutableListOf<Int>()
        testApplication {
            environment { config = createTestConfig("$mongoUrl/?appName=$SERVICE", supabaseServiceRole, supabaseSigningSecret) }
            application {
                configureContext(signupHandler = { _, _, _, _ -> SignupSuccess("id", email("reader@example.com")) })
            }
            startApplication()
            val database: MongoDatabase by application.dependencies
            database.listCollectionNames().toList()
            whileRunning += openConnections()
        }

        When("it stops") {
            Then("its connections to the database are closed") {
                whileRunning.single() shouldBeGreaterThan 0
                eventually(CLOSING_WAIT) { openConnections() shouldBe 0 }
            }
        }
    }
})
