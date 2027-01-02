package org.opira.book.adapters.inbound.routers

import com.mongodb.client.model.Filters.eq
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.firstOrNull
import org.bson.Document
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.AdminUpdateUserPayload
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserSaved
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val USER_ID = "reader-1"
private const val LOWER_CASE = "reader.new@example.com"

/** The auth server keeps every email in lower case, and the same address in other capitals is the same person. */
class EmailCapitalsTest : BehaviorSpec({

    val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
    install(TestContainerProjectExtension(mongo))
    val mongoUrl = "mongodb://${mongo.host}:${mongo.getMappedPort(MONGO_PORT)}"
    val database = createMongoDatabase(mongoUrl, "books-db")
    val users = database.getCollection<Document>("users")

    suspend fun storedEmail(userId: String): String? = users.find(eq("authUserId", userId)).firstOrNull()?.getString("email")

    /** The API, with an auth server that accepts every account and answers with the email it was given, as the real adapter does. */
    suspend fun withApi(block: suspend (HttpClient) -> Unit) = testApplication {
        val authServer = mockk<SupabaseAuthRepository>()
        coEvery { authServer.saveUser(any()) } returns UserSaved
        environment { config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret) }
        application {
            dependencies.provide { database }
            dependencies.provide { authServer }
            configureContext(signupHandler = { email, _, _, _ -> SignupSuccess(USER_ID, email) })
            configureUserApiRouting()
        }
        block(createHttpClientForTesting())
    }

    suspend fun HttpClient.signUp(email: String, username: String): HttpResponse = post("/auth/signup") {
        contentType(Json)
        setBody(RegistrationPayload(username = username, email = email, password = "Reader-Passw0rd!"))
    }

    Given("someone who signed up with capitals in their email") {
        withApi { it.signUp("Reader.New@Example.com", "reader").status shouldBe OK }

        Then("it is stored in lower case, as the auth server keeps it") {
            storedEmail(USER_ID) shouldBe LOWER_CASE
        }

        listOf(LOWER_CASE, "Reader.New@Example.com", "READER.NEW@EXAMPLE.COM").forEach { spelling ->
            When("the address is looked for as $spelling") {
                Then("it is taken, and it is theirs") {
                    withApi { client ->
                        client.get("/auth/mail-check/$spelling").status shouldBe OK
                        client.get("/users/by-email/$spelling") { bearerAuth(accessToken.orEmpty()) }.body<UserDto>().userId shouldBe USER_ID
                    }
                }
            }
        }

        When("someone else signs up with the same address in lower case") {
            Then("the form says that it is taken") {
                withApi { client ->
                    val answer = client.signUp(LOWER_CASE, "other")
                    answer.status shouldBe BadRequest
                    answer.body<ApiFieldError>().fieldErrors shouldBe mapOf("email" to listOf("User with email $LOWER_CASE already exists"))
                }
            }
        }

        When("an admin moves them to another address, typed with capitals") {
            Then("the new one is stored and shown in lower case") {
                withApi { client ->
                    val answer = client.put("/admin/users/$USER_ID") {
                        bearerAuth(accessToken.orEmpty())
                        contentType(Json)
                        setBody(
                            AdminUpdateUserPayload(
                                email = "Reader.Moved@Example.com", lastName = "New", firstName = "Reader", phoneNumber = "1", address = "Here",
                            )
                        )
                    }
                    answer.status shouldBe OK
                    answer.body<UserDto>().email shouldBe "reader.moved@example.com"
                    storedEmail(USER_ID) shouldBe "reader.moved@example.com"
                }
            }
        }
    }
})
