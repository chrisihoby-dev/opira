package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.common.ExperimentalKotest
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.headers
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.mockk.mockk
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.firstOrNull
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.mongodb.client.model.Filters.eq
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureNotificationRouting
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserNotificationSettings
import org.opira.user.application.ports.inbound.notification.NotifyUserUseCase
import org.opira.user.application.ports.inbound.notification.invoke
import org.opira.user.domain.core.NotificationDeliveryResult
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.adapters.outbound.user.dtos.UserNotificationSettingsDto
import org.opira.common.config.apiJsonConfig
import org.opira.common.notifications.Notification
import org.opira.common.notifier.MessageType
import org.opira.common.utils.AUTH_URL
import org.opira.common.utils.accessToken
import org.opira.common.utils.claims
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.expiredAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

@OptIn(ExperimentalKotest::class, ExperimentalCoroutinesApi::class)
class NotificationRoutingTest : BehaviorSpec({

    // Set up a MongoDB container for testing
    val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
        .withExposedPorts(27017)

    install(TestContainerProjectExtension(mongoDBContainer))

    val mongoHost = mongoDBContainer.host
    val mongoPort = mongoDBContainer.getMappedPort(27017)
    val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"
    val mongoDatabase = createMongoDatabase(mongoConnectionString, "books-db")
    val settingsCollection = mongoDatabase.getCollection<MongoUserNotificationSettings>("notification_settings")

    val signupSuccessFn: SignupHandler = { _, _, _, _ -> SignupSuccess("09012019", email("test@example.com")) }
    val testAuthUserId = "some-subject" // Matches testAuthUserId in Token claims

    afterEach {
        settingsCollection.drop()
    }

    Given("the Notification Settings update route") {

        val updatePayload = UpdateNotificationSettingsPayload(
            fcmToken = "token-12345",
            isPushEnabled = true,
            platform = "ios"
        )

        When("a request is authorized and settings are valid") {
            val mockSupabase = mockk<SupabaseAuthRepository>(relaxed = true)

            Then("it should return 200 OK and store the settings in MongoDB") {
                testApplication {
                    val clientTest = createClient {
                        install(ContentNegotiation) {
                            json(apiJsonConfig)
                        }
                        install(Resources)
                    }

                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }

                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val response = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                        setBody(updatePayload)
                    }

                    response shouldHaveStatus OK
                    val body = response.body<UserNotificationSettingsDto>()
                    body.userId shouldBe testAuthUserId
                    body.fcmToken shouldBe "token-12345"
                    body.isPushEnabled shouldBe true
                    body.platform shouldBe "ios"

                    val mongoSettings = settingsCollection.find().firstOrNull()
                    mongoSettings.shouldNotBeNull()
                    mongoSettings.userId shouldBe testAuthUserId
                    mongoSettings.fcmToken shouldBe "token-12345"
                    mongoSettings.platform shouldBe "ios"
                }
            }
        }

        When("a request is unauthorized") {
            Then("it should return 401 Unauthorized") {
                testApplication {
                    val clientTest = createClient {
                        install(ContentNegotiation) {
                            json(apiJsonConfig)
                        }
                        install(Resources)
                    }

                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }

                    application {
                        dependencies.provide { mongoDatabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val response = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $expiredAccessToken")
                        }
                        setBody(updatePayload)
                    }

                    response shouldHaveStatus Unauthorized
                }
            }
        }

        When("different users register the same push token") {
            val mockSupabase = mockk<SupabaseAuthRepository>(relaxed = true)

            Then("the older registration should have its token cleared and set to null") {
                testApplication {
                    val clientTest = createClient {
                        install(ContentNegotiation) {
                            json(apiJsonConfig)
                        }
                        install(Resources)
                    }

                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }

                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    // 1. User A (testAuthUserId) registers "shared-token-999"
                    val responseA = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers { append(Authorization, "Bearer $accessToken") }
                        setBody(
                            UpdateNotificationSettingsPayload(
                            fcmToken = "shared-token-999",
                            isPushEnabled = true,
                            platform = "android"
                        )
                        )
                    }
                    responseA shouldHaveStatus OK

                    // 2. User B (other-user-subject) registers the exact same "shared-token-999"
                    val otherAccessToken = JWT.create().withSubject("other-user-subject")
                        .withAudience("authenticated")
                        .withIssuer(AUTH_URL)
                        .withClaim("app_metadata", claims)
                        .withExpiresAt(Date.from(LocalDateTime.now().plusDays(10).toInstant(ZoneOffset.UTC)))
                        .sign(Algorithm.HMAC256(supabaseSigningSecret))

                    val responseB = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers { append(Authorization, "Bearer $otherAccessToken") }
                        setBody(
                            UpdateNotificationSettingsPayload(
                            fcmToken = "shared-token-999",
                            isPushEnabled = true,
                            platform = "android"
                        )
                        )
                    }
                    responseB shouldHaveStatus OK

                    // 3. Verify in database:
                    // User B has the token
                    val settingsB = settingsCollection.find(eq("userId", "other-user-subject")).firstOrNull()
                    settingsB.shouldNotBeNull()
                    settingsB.fcmToken shouldBe "shared-token-999"

                    // User A has its token cleared to null, but isPushEnabled remains true
                    val settingsA = settingsCollection.find(eq("userId", testAuthUserId)).firstOrNull()
                    settingsA.shouldNotBeNull()
                    settingsA.fcmToken shouldBe null
                    settingsA.isPushEnabled shouldBe true
                }
            }
        }

        When("a user explicitly clears their push token (on sign-out)") {
            val mockSupabase = mockk<SupabaseAuthRepository>(relaxed = true)

            Then("their stored token should be cleared and set to null in the database") {
                testApplication {
                    val clientTest = createClient {
                        install(ContentNegotiation) {
                            json(apiJsonConfig)
                        }
                        install(Resources)
                    }

                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }

                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    // 1. User A registers "active-token-888"
                    val responseA = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers { append(Authorization, "Bearer $accessToken") }
                        setBody(
                            UpdateNotificationSettingsPayload(
                            fcmToken = "active-token-888",
                            isPushEnabled = true,
                            platform = "android"
                        )
                        )
                    }
                    responseA shouldHaveStatus OK

                    // 2. User A explicitly clears the token via clearToken = true payload
                    val responseClear = clientTest.put("/users/notifications/settings") {
                        contentType(Json)
                        headers { append(Authorization, "Bearer $accessToken") }
                        setBody(
                            UpdateNotificationSettingsPayload(
                            fcmToken = null,
                            isPushEnabled = true,
                            platform = "android",
                            clearToken = true
                        )
                        )
                    }
                    responseClear shouldHaveStatus OK

                    // 3. Verify in database: fcmToken is null, isPushEnabled remains true
                    val settingsAfter = settingsCollection.find(com.mongodb.client.model.Filters.eq("userId", testAuthUserId)).firstOrNull()
                    settingsAfter.shouldNotBeNull()
                    settingsAfter.fcmToken shouldBe null
                    settingsAfter.isPushEnabled shouldBe true
                }
            }
        }
    }

    Given("the Notification WebSocket route") {

        When("an authorized client connects to /notifications/stream") {
            val mockSupabase = mockk<SupabaseAuthRepository>(relaxed = true)

            Then("it should establish a session and deliver a notification end-to-end") {
                testApplication {
                    val clientTest = createClient {
                        install(WebSockets)
                        install(ContentNegotiation) { json(apiJsonConfig) }
                        install(Resources)
                    }

                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }

                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureNotificationRouting()
                    }

                    clientTest.webSocket("/notifications/stream", request = {
                        headers { append(Authorization, "Bearer $accessToken") }
                    }) {
                        // Give the server handler a moment to reach registry.register() before
                        // we attempt to send through the adapter.
                        kotlinx.coroutines.delay(100.milliseconds)

                        // Resolve the adapter from DI *inside* the webSocket block where the
                        // testApplication coroutine scope is still active.
                        val notifyUserUseCase: NotifyUserUseCase by application.dependencies

                        val sendResult = notifyUserUseCase(testAuthUserId, "Live Integration Notification")
                        sendResult shouldBe NotificationDeliveryResult.Success.Realtime

                        // The server pushed a frame through the registered session — read it.
                        val incomingFrame = incoming.receive()
                        incomingFrame.shouldNotBeNull()
                        (incomingFrame is Frame.Text) shouldBe true

                        val text = (incomingFrame as Frame.Text).readText()
                        val notification = apiJsonConfig.decodeFromString<Notification>(text)
                        notification.text shouldBe "Live Integration Notification"
                        notification.type shouldBe MessageType.INFO
                    }
                }
            }
        }
    }
})
