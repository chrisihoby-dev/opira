package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.equals.shouldBeEqual
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import java.lang.System.getenv
import kotlin.time.Instant
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class AuthRoutingTest : BehaviorSpec() {

    init {
        // Set up a MongoDB container
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        // Get MongoDB connection string
        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        // Set up MongoDB client and repositories
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "books-db")

        val mongoUserCommandRepository = MongoUserCommandRepository(mongoDatabase)
        val userFinder: UserFinder = MongoUserFinder(mongoDatabase)

        val user = MongoUser(
            username = "test",
            email = "test@gmail.com",
            firstName = null,
            lastName = null,
            profilePicture = null,
            authUserId = "e326864e-fef6-4452-a0e1-fc269437fd12",
            createdAt = Instant.parse("2025-02-28T16:59:03.563Z"),
            lastLoginDate = Instant.parse("2025-02-28T16:59:03.563Z"),
            updatedAt = Instant.parse("2025-02-28T16:59:03.563Z"),
            emailVerified = false,
            lastIp = null
        )
        val supabaseSigningSecret = getenv("SUPABASE_SIGNING_SECRET")
        val supabaseServiceRole = getenv("SUPABASE_SERVICE_ROLE")
        val signupSuccessFn: SignupHandler = { _, _, _, _ -> SignupSuccess("09012019", email("iaikoAdryel@gmail.com")) }

        beforeEach {
            mongoUserCommandRepository.insertClient(user)
        }
        afterEach {
            mongoUserCommandRepository.deleteAll()
        }

        Given("Auth endpoints for email and username checking") {

            When("checking email existence for a non-existent email") {
                Then("it should return 404 NotFound") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }
                        val response = clientTest.get("/auth/mail-check/chris@gmail.com") {
                            contentType(Json)
                        }
                        val responseBody = response.body<ApiError>()
                        responseBody shouldNotBeNull {
                            code shouldBe 404
                            errorMessages.size shouldBe 1
                            errorMessages.first() shouldBeEqual "User with email 'chris@gmail.com' not found"
                        }
                        response shouldHaveStatus NotFound
                    }
                }
            }

            When("checking email existence for an existing email") {
                Then("it should return 200 OK with success message") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }
                        val response = clientTest.get("/auth/mail-check/test@gmail.com") {
                            contentType(Json)
                        }
                        val responseBody = response.body<ApiSuccess>()
                        responseBody shouldNotBeNull {
                            successMessage shouldContain "test@gmail.com"
                        }

                        response shouldHaveStatus HttpStatusCode.OK
                    }
                }
            }

            When("checking username existence for a non-existent username") {
                Then("it should return 404 NotFound") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }
                        val response = clientTest.get("/auth/username-check/chris") {
                            contentType(Json)
                        }
                        val responseBody = response.body<ApiError>()
                        responseBody shouldNotBeNull {
                            code shouldBe 404
                            errorMessages.size shouldBe 1
                            errorMessages.first() shouldBeEqual "User with username 'chris' not found"
                        }
                        response shouldHaveStatus NotFound
                    }
                }
            }

            When("checking username existence for an existing user") {
                Then("it should return 200 OK with success message") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }
                        val response = clientTest.get("/auth/username-check/test") {
                            contentType(Json)
                        }
                        val responseBody = response.body<ApiSuccess>()
                        responseBody shouldNotBeNull {
                            successMessage shouldContain "test"
                        }
                        response shouldHaveStatus HttpStatusCode.OK
                    }
                }
            }

            When("registering a new user") {
                Then("it should return 200 OK and persist the user") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext(signupHandler = signupSuccessFn)
                            configureUserApiRouting()
                        }
                        val response = clientTest.post("/auth/signup") {
                            contentType(Json)
                            setBody(
                                RegistrationPayload(
                                    username = "iaikoAdryel",
                                    email = "iaikoAdryel@gmail.com",
                                    userId = "09012019",
                                    password = "xxxx",
                                )
                            )
                        }
                        println(response.bodyAsText())
                        val responseBody = response.body<ApiSuccess>()
                        responseBody shouldNotBeNull {
                            successMessage shouldContain "Client created successfully"
                        }
                        response shouldHaveStatus HttpStatusCode.OK
                        val createdUser = userFinder.findUserByUsername("iaikoAdryel")
                        createdUser shouldNotBeNull {
                            email?.value shouldBe "iaikoadryel@gmail.com"
                            username?.shouldBeEqual("iaikoAdryel")
                            userId?.shouldBeEqual("09012019")
                            roles shouldBe listOf("user")
                        }
                    }
                }
            }

            When("an attacker attempts privilege escalation by providing admin role in signup") {
                Then("it must assign only the user role and ignore requested admin role") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext(signupHandler = signupSuccessFn)
                            configureUserApiRouting()
                        }
                        val maliciousPayload = """
                            {
                                "username": "attacker",
                                "email": "attacker@gmail.com",
                                "userId": "attacker-id",
                                "password": "password123",
                                "roles": ["admin"]
                            }
                        """.trimIndent()
                        val response = clientTest.post("/auth/signup") {
                            contentType(Json)
                            setBody(maliciousPayload)
                        }
                        response shouldHaveStatus HttpStatusCode.OK
                        val createdUser = userFinder.findUserByUsername("attacker")
                        createdUser.shouldNotBeNull()
                        createdUser.roles shouldBe listOf("user")
                    }
                }
            }

            When("registering a user that already exists") {
                Then("it should return 400 BadRequest with field errors") {
                    testApplication {
                        val clientTest = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext(signupHandler = signupSuccessFn)
                            configureUserApiRouting()
                        }
                        val response = clientTest.post("/auth/signup") {
                            contentType(Json)
                            setBody(
                                RegistrationPayload(
                                    username = "test",
                                    email = "test@gmail.com",
                                    userId = "09012019",
                                    password = "xxxx",
                                )
                            )
                        }
                        val responseBody = response.body<ApiFieldError>()
                        responseBody shouldNotBeNull {
                            code shouldBe 400
                            fieldErrors.size shouldBe 2
                            fieldErrors["username"]?.first()?.shouldBeEqual("User with user name test already exists")
                            fieldErrors["mail"]?.first()?.shouldBeEqual("User with mail test@gmail.com already exists")
                        }
                        response shouldHaveStatus HttpStatusCode.BadRequest
                    }
                }
            }
        }
    }
}
