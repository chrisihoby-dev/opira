package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ADMIN = "boss@example.org"

/** The whole book API against a fake auth server: what the auto-confirm setting really does to a new account. */
class SignupConfirmationTest : BehaviorSpec({

    val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
    install(TestContainerProjectExtension(mongo))
    val mongoUrl = "mongodb://${mongo.host}:${mongo.getMappedPort(27017)}"

    /** What the auth server was told about each new account: is its email confirmed? */
    val confirmed = ConcurrentHashMap<String, Boolean>()
    val mailed = ConcurrentHashMap.newKeySet<String>()

    val authServer = embeddedServer(Netty, port = 0) {
        routing {
            post("/auth/v1/admin/users") {
                val account = Json.parseToJsonElement(call.receiveText()).jsonObject
                val email = account.getValue("email").jsonPrimitive.content
                confirmed[email] = account.getValue("email_confirm").jsonPrimitive.boolean
                call.respondText("""{"id":"id-of-$email","aud":"authenticated"}""", ContentType.Application.Json)
            }
            post("/auth/v1/resend") {
                mailed += Json.parseToJsonElement(call.receiveText()).jsonObject.getValue("email").jsonPrimitive.content
                call.respondText("{}", ContentType.Application.Json)
            }
        }
    }.start(wait = false)
    afterSpec { authServer.stop() }

    /** Starts the API with [setting] (null leaves it unset) and a bootstrap admin, then signs up [name]. */
    suspend fun signUp(name: String, setting: String?): ApiSignupSuccess {
        val authUrl = "http://localhost:${authServer.engine.resolvedConnectors().first().port}"
        val database = createMongoDatabase(mongoUrl, "books-db-$name")
        val answers = mutableListOf<ApiSignupSuccess>()
        confirmed.clear()
        mailed.clear()
        testApplication {
            environment {
                config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret, authUrl).apply {
                    setting?.let { put("supabase.auth.autoConfirmEmail", it) }
                    put("admin.bootstrap.email", ADMIN)
                    put("admin.bootstrap.password", "Boss-Passw0rd!")
                }
            }
            application {
                dependencies.provide { database }
                configureContext()
                configureUserApiRouting()
            }
            val response = createHttpClientForTesting().post("/auth/signup") {
                contentType(ContentType.Application.Json)
                setBody(RegistrationPayload(username = name, email = "$name@example.org", password = "Reader-Passw0rd!"))
            }
            response shouldHaveStatus HttpStatusCode.OK
            answers += response.body<ApiSignupSuccess>()
            eventually(10.seconds) { confirmed.containsKey(ADMIN) shouldBe true }
        }
        return answers.single()
    }

    Given("a book API told nothing about confirming emails") {
        When("someone signs up") {
            Then("the account stays closed until the mailed link is followed, while the bootstrap admin is open at once") {
                signUp("careful", setting = null).emailConfirmationRequired shouldBe true

                confirmed shouldBe mapOf("careful@example.org" to false, ADMIN to true)
                mailed shouldBe setOf("careful@example.org")
            }
        }
    }

    Given("a book API told to confirm emails by itself") {
        When("someone signs up") {
            Then("the account is open at once and no mail is sent") {
                signUp("quick", setting = "true").emailConfirmationRequired shouldBe false

                confirmed shouldBe mapOf("quick@example.org" to true, ADMIN to true)
                mailed shouldBe emptySet<String>()
            }
        }
    }
})
