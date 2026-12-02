package org.opira.book.adapters.inbound.routers

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm.HMAC256
import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.string.shouldContain
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import java.time.LocalDateTime.now
import java.time.ZoneOffset
import java.util.Date
import kotlin.time.Instant
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoTokenRevocationRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.utils.AUTH_URL
import org.opira.common.utils.accessToken
import org.opira.common.utils.claims
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.secretKey
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val TEST_DB_NAME = "auth-logout-test-db"
private const val LOGOUT_PATH = "/auth/logout"
private const val USER_ID = "some-subject"
private const val OTHER_USER_ID = "other-subject"
private const val DAYS_VALIDITY = 5L

class AuthLogoutRoutingTest : BehaviorSpec({

    val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
        .withExposedPorts(MONGO_PORT)

    install(TestContainerProjectExtension(mongoDBContainer))

    val mongoHost = mongoDBContainer.host
    val mongoPort = mongoDBContainer.getMappedPort(MONGO_PORT)
    val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"
    val mongoDatabase = createMongoDatabase(mongoConnectionString, TEST_DB_NAME)

    val mongoUserCommandRepository = MongoUserCommandRepository(mongoDatabase)
    val tokenRevocationRepository = MongoTokenRevocationRepository(mongoDatabase)

    val otherAccessToken = JWT.create().withSubject(OTHER_USER_ID)
        .withAudience("authenticated")
        .withIssuer(AUTH_URL)
        .withClaim("app_metadata", claims)
        .withExpiresAt(Date.from(now().plusDays(DAYS_VALIDITY).toInstant(ZoneOffset.UTC)))
        .sign(HMAC256(secretKey))

    val testUser = MongoUser(
        username = "test_logout_user",
        email = "logout@mail.com",
        firstName = "Test",
        lastName = "User",
        profilePicture = null,
        authUserId = USER_ID,
        createdAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        lastLoginDate = Instant.parse("2025-02-28T16:59:03.563Z"),
        updatedAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        emailVerified = true,
        lastIp = null,
        phoneNumber = "111",
        address = "123 Test St"
    )

    val otherUser = MongoUser(
        username = "other_active_user",
        email = "other@mail.com",
        firstName = "Other",
        lastName = "User",
        profilePicture = null,
        authUserId = OTHER_USER_ID,
        createdAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        lastLoginDate = Instant.parse("2025-02-28T16:59:03.563Z"),
        updatedAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        emailVerified = true,
        lastIp = null,
        phoneNumber = "222",
        address = "456 Other Ave"
    )

    beforeEach {
        mongoUserCommandRepository.insertClient(testUser)
        mongoUserCommandRepository.insertClient(otherUser)
    }

    afterEach {
        mongoUserCommandRepository.deleteAll()
        tokenRevocationRepository.deleteAll()
    }

    Given("the authentication logout endpoint") {

        When("an unauthenticated request is made to /auth/logout") {
            Then("it should return 401 Unauthorized") {
                testApplication {
                    val client = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, "dummy-role", secretKey)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        configureContext()
                        configureUserApiRouting()
                    }

                    val response = client.post(LOGOUT_PATH)

                    response shouldHaveStatus Unauthorized
                }
            }
        }

        When("a valid authenticated user calls /auth/logout") {
            Then("it should revoke the token and reject subsequent requests with that token") {
                testApplication {
                    val client = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, "dummy-role", secretKey)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        configureContext()
                        configureUserApiRouting()
                    }

                    // 1. Verify that the token initially works for protected endpoints
                    val initialResponse = client.get("/users/by-id/$USER_ID") {
                        headers { append(Authorization, "Bearer $accessToken") }
                    }
                    initialResponse shouldHaveStatus OK

                    // 2. Call logout with the active token
                    val logoutResponse = client.post(LOGOUT_PATH) {
                        headers { append(Authorization, "Bearer $accessToken") }
                    }
                    logoutResponse shouldHaveStatus OK
                    logoutResponse.bodyAsText() shouldContain "Token revoked successfully"

                    // 3. Re-request protected endpoint with the revoked token -> must return 401
                    val subsequentResponse = client.get("/users/by-id/$USER_ID") {
                        headers { append(Authorization, "Bearer $accessToken") }
                    }
                    subsequentResponse shouldHaveStatus Unauthorized

                    // 4. Verify that another user's unrevoked token still works
                    val otherUserResponse = client.get("/users/by-id/$OTHER_USER_ID") {
                        headers { append(Authorization, "Bearer $otherAccessToken") }
                    }
                    otherUserResponse shouldHaveStatus OK
                }
            }
        }
    }
})
