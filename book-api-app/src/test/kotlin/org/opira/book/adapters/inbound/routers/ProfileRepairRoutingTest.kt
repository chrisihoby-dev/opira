package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeSingleton
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.mockk
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.EmailConflictDto
import org.opira.common.adapters.outbound.user.dtos.ProfileRepairResponse
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.UserEntity
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val REPAIR = "/admin/users/repair"
private const val CONFLICTS = "/admin/users/conflicts"

private fun googleAccount(userId: String, email: String) =
    AuthAccount(userId = userId, email = email(email), fromProvider = true, emailVerified = true)

class ProfileRepairRoutingTest : BehaviorSpec() {
    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(container))
        val mongoUrl = "mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}"
        val database = createMongoDatabase(mongoUrl, "books-db")
        val commands = MongoUserCommandRepository(database)
        val finder = MongoUserFinder(database)

        /** Starts the API as it is wired, with only the auth server replaced: its accounts are what [fetchAccounts] gives. */
        fun withApi(fetchAccounts: () -> List<AuthAccount>, test: suspend (HttpClient) -> Unit) = testApplication {
            val authServer = mockk<SupabaseAuthRepository>()
            coEvery { authServer.fetchAccounts() } answers { fetchAccounts() }
            environment { config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret) }
            application {
                dependencies.provide { database }
                dependencies.provide<SupabaseAuthRepository> { authServer }
                configureContext()
                configureUserApiRouting()
            }
            test(createHttpClientForTesting())
        }

        afterEach { commands.deleteAll() }

        Given("an admin on the page of the users") {
            When("they start the repair, with one user missing and one whose email is on another profile") {
                Then("the first gets a profile, the second is listed, and the list can be read again later") {
                    commands.saveUser(UserEntity(userId = "reader-1", email = email("sam@mail.example"), username = "sam", roles = listOf("user")))
                    val accounts = listOf(googleAccount("google-1", "alex@mail.example"), googleAccount("google-2", "sam@mail.example"))

                    withApi({ accounts }) { client ->
                        val response = client.post(REPAIR) { bearerAuth(accessToken.orEmpty()) }

                        response shouldHaveStatus OK
                        (val repaired, val failed, val conflicts) = response.body<ProfileRepairResponse>()
                        repaired shouldBe 1
                        failed shouldBe 0
                        finder.findUserById("google-1")?.username shouldBe "alex"
                        conflicts.shouldBeSingleton {
                            it shouldBe EmailConflictDto(
                                userId = "google-2",
                                email = "sam@mail.example",
                                heldByUserId = "reader-1",
                                heldByUsername = "sam",
                                holderHasAccount = false,
                                since = it.since,
                            )
                        }

                        client.get(CONFLICTS) { bearerAuth(accessToken.orEmpty()) }.body<List<EmailConflictDto>>() shouldBe conflicts
                    }
                }
            }

            When("the auth server does not answer") {
                Then("it should return 503, without the cause") {
                    withApi({ error("http://auth.internal is unreachable") }) { client ->
                        val response = client.post(REPAIR) { bearerAuth(accessToken.orEmpty()) }

                        response shouldHaveStatus ServiceUnavailable
                        response.body<ApiError>().errorMessages shouldBe
                            listOf("The profiles could not be compared with the accounts. Try again later.")
                    }
                }
            }
        }

        Given("someone who is not an admin") {
            mapOf("a signed-in user" to regularUserAccessToken to Forbidden, "a visitor" to null to Unauthorized).forEach { (who, status) ->
                val (name, token) = who

                When("$name asks for the repair or its list") {
                    Then("it should return $status, and repair nothing") {
                        withApi({ listOf(googleAccount("google-1", "alex@mail.example")) }) { client ->
                            client.post(REPAIR) { token?.let { bearerAuth(it) } } shouldHaveStatus status
                            client.get(CONFLICTS) { token?.let { bearerAuth(it) } } shouldHaveStatus status

                            finder.findUserById("google-1") shouldBe null
                        }
                    }
                }
            }
        }
    }
}
