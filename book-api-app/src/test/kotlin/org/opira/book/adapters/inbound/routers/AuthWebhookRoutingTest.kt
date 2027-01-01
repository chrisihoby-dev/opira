package org.opira.book.adapters.inbound.routers

import com.mongodb.client.model.Filters.eq
import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.server.config.ApplicationConfigurationException
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseAuthRecord
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseWebhookPayload
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.utils.TEST_WEBHOOK_SECRET
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.user.application.ports.outbound.search.UserFinder
import org.bson.Document
import org.opira.user.domain.core.UserEntity
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val DB_NAME = "books-db"
private const val WEBHOOK_PATH = "/api/v1/webhooks/auth-sync"
private const val SECRET_HEADER = "X-Webhook-Secret"
private const val VALID_SECRET = TEST_WEBHOOK_SECRET
private const val INVALID_SECRET = "wrong-secret"
private const val TEST_AUTH_ID = "99887766-5544-3322-1100-aabbccddeeff"
private const val TEST_EMAIL = "sso.user@example.com"
private const val TEST_FULL_NAME = "John Doe"
private const val TEST_FIRST_NAME = "John"
private const val TEST_LAST_NAME = "Doe"
private const val TEST_AVATAR_URL = "https://lh3.googleusercontent.com/a/test-avatar"
private const val TEST_CONFIRMED_AT = "2026-12-22T12:48:16.774Z"
private const val TEST_MAILED_AT = "2026-12-22T12:41:03.112Z"

/**
 * One event as the auth server's trigger sends it: the whole `auth.users` row as JSON (here the columns the book API
 * reads, and two it ignores). [emailConfirmedAt] stays null until the auth server has confirmed the email.
 */
private fun googleSignInEvent(
    type: String,
    emailConfirmedAt: String?,
    id: String = TEST_AUTH_ID,
    email: String = TEST_EMAIL,
): String {
    val confirmedAt = emailConfirmedAt?.let { "\"$it\"" } ?: "null"
    return """
        {"type": "$type", "table": "users", "schema": "auth", "old_record": null,
         "record": {"id": "$id", "aud": "authenticated", "role": "authenticated", "email": "$email",
                    "email_confirmed_at": $confirmedAt,
                    "raw_app_meta_data": {"provider": "google", "providers": ["google"]},
                    "raw_user_meta_data": {"full_name": "$TEST_FULL_NAME", "avatar_url": "$TEST_AVATAR_URL"}}}
    """.trimIndent()
}

/**
 * An update of an account made by email, as the trigger sends it. The auth server sets [confirmationSentAt] when it mails
 * the link and [emailConfirmedAt] when the link is followed, or at once with auto-confirm, which mails nothing.
 */
private fun emailAccountUpdate(confirmationSentAt: String?, emailConfirmedAt: String?): String {
    fun quoted(value: String?) = value?.let { "\"$it\"" } ?: "null"
    return """
        {"type": "UPDATE", "table": "users", "schema": "auth", "old_record": null,
         "record": {"id": "$TEST_AUTH_ID", "aud": "authenticated", "role": "authenticated", "email": "$TEST_EMAIL",
                    "confirmation_sent_at": ${quoted(confirmationSentAt)},
                    "email_confirmed_at": ${quoted(emailConfirmedAt)},
                    "raw_app_meta_data": {"provider": "email", "providers": ["email"], "roles": ["user", "admin"]},
                    "raw_user_meta_data": {"username": "from_the_event", "full_name": "$TEST_FULL_NAME"}}}
    """.trimIndent()
}

class AuthWebhookRoutingTest : BehaviorSpec() {

    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(MONGO_PORT)

        install(TestContainerProjectExtension(mongoDBContainer))

        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(MONGO_PORT)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        val mongoDatabase = createMongoDatabase(mongoConnectionString, DB_NAME)
        val mongoUserCommandRepository = MongoUserCommandRepository(mongoDatabase)
        val userFinder: UserFinder = MongoUserFinder(mongoDatabase)

        afterEach {
            mongoUserCommandRepository.deleteAll()
        }

        /** Starts the API on the test database and hands [test] a function that sends it an event, with the right secret. */
        fun withWebhook(test: suspend (send: suspend (String) -> HttpResponse) -> Unit) = testApplication {
            val client = createHttpClientForTesting()
            environment { config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret") }
            application {
                dependencies.provide { mongoDatabase }
                dependencies.provide { mongoUserCommandRepository }
                dependencies.provide<UserFinder> { userFinder }

                configureContext()
                configureUserApiRouting()
            }
            test { event ->
                client.post(WEBHOOK_PATH) {
                    header(SECRET_HEADER, VALID_SECRET)
                    contentType(Json)
                    setBody(event)
                }
            }
        }

        Given("Supabase auth-sync webhook endpoint") {

            When("a request arrives without the X-Webhook-Secret header") {
                Then("it should return 401 Unauthorized") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val response = client.post(WEBHOOK_PATH) {
                            contentType(Json)
                            setBody("{}")
                        }

                        response shouldHaveStatus Unauthorized
                        response.bodyAsText() shouldBe "Invalid webhook secret"
                    }
                }
            }

            When("a request arrives with an incorrect X-Webhook-Secret header") {
                Then("it should return 401 Unauthorized") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val response = client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, INVALID_SECRET)
                            contentType(Json)
                            setBody("{}")
                        }

                        response shouldHaveStatus Unauthorized
                        response.bodyAsText() shouldBe "Invalid webhook secret"
                    }
                }
            }

            When("a valid Supabase INSERT event is received with valid secret") {
                Then("it should return 200 OK and persist the SSO user in MongoDB") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val payload = SupabaseWebhookPayload(
                            type = "INSERT",
                            table = "users",
                            schema = "auth",
                            record = SupabaseAuthRecord(
                                id = TEST_AUTH_ID,
                                email = TEST_EMAIL,
                                rawUserMetaData = mapOf(
                                    "full_name" to JsonPrimitive(TEST_FULL_NAME),
                                    "avatar_url" to JsonPrimitive(TEST_AVATAR_URL)
                                )
                            )
                        )

                        val response = client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, VALID_SECRET)
                            contentType(Json)
                            setBody(payload)
                        }

                        response shouldHaveStatus OK
                        response.bodyAsText() shouldBe "Webhook processed successfully"

                        val persistedUser = userFinder.findUserByEmail(email(TEST_EMAIL))
                        persistedUser.shouldNotBeNull()
                        persistedUser.userId shouldBe TEST_AUTH_ID
                        persistedUser.email shouldBe email(TEST_EMAIL)
                        persistedUser.firstName shouldBe TEST_FIRST_NAME
                        persistedUser.name shouldBe TEST_LAST_NAME
                        persistedUser.picture shouldBe TEST_AVATAR_URL
                    }
                }
            }

            When("a Supabase UPDATE event is received for an existing SSO user") {
                Then("it should keep everything the user chose, their name and picture included") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        // A user who changed their profile here; the auth server then sends the name and picture Google gave it
                        mongoUserCommandRepository.saveUser(
                            UserEntity(
                                userId = TEST_AUTH_ID,
                                email = email(TEST_EMAIL),
                                username = "custom_username",
                                roles = listOf("user"),
                                firstName = "OldFirst",
                                lastName = "OldLast",
                                phoneNumber = "123456789",
                                address = "456 Existing St",
                                picture = "https://old.com/avatar.png"
                            )
                        )

                        val updatePayload = SupabaseWebhookPayload(
                            type = "UPDATE",
                            table = "users",
                            schema = "auth",
                            record = SupabaseAuthRecord(
                                id = TEST_AUTH_ID,
                                email = TEST_EMAIL,
                                rawUserMetaData = mapOf(
                                    "full_name" to JsonPrimitive("Updated GoogleName"),
                                    "avatar_url" to JsonPrimitive("https://google.com/updated-avatar.png")
                                ),
                                rawAppMetaData = mapOf(
                                    "provider" to JsonPrimitive("google")
                                )
                            )
                        )

                        val response = client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, VALID_SECRET)
                            contentType(Json)
                            setBody(updatePayload)
                        }

                        response shouldHaveStatus OK
                        response.bodyAsText() shouldBe "Webhook processed successfully"

                        val updatedUser = userFinder.findUserByEmail(email(TEST_EMAIL))
                        updatedUser.shouldNotBeNull()
                        updatedUser.userId shouldBe TEST_AUTH_ID
                        updatedUser.email shouldBe email(TEST_EMAIL)
                        updatedUser.firstName shouldBe "OldFirst"
                        updatedUser.name shouldBe "OldLast"
                        updatedUser.picture shouldBe "https://old.com/avatar.png"
                        updatedUser.phoneNumber shouldBe "123456789"
                        updatedUser.address shouldBe "456 Existing St"
                        updatedUser.username shouldBe "custom_username"
                    }
                }
            }

            When("the events of one new Google sign-in arrive out of order") {
                // The auth server inserts a new Google user unconfirmed and confirms the email in a later update
                // (supabase/auth v2.198.0, internal/api/external.go). Its trigger sends every change at once, so the
                // book API may handle them in any order, and an older "not confirmed" may come last.
                Then("they leave one user, verified, named from Google, with the username and role of a new user") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val responses = listOf(
                            googleSignInEvent("UPDATE", emailConfirmedAt = TEST_CONFIRMED_AT),
                            googleSignInEvent("INSERT", emailConfirmedAt = null),
                            googleSignInEvent("UPDATE", emailConfirmedAt = null),
                        ).map { event ->
                            client.post(WEBHOOK_PATH) {
                                header(SECRET_HEADER, VALID_SECRET)
                                contentType(Json)
                                setBody(event)
                            }
                        }

                        responses.forEach { it shouldHaveStatus OK }
                        mongoDatabase.getCollection<Document>("users")
                            .countDocuments(eq("authUserId", TEST_AUTH_ID)) shouldBe 1
                        val user = userFinder.findUserById(TEST_AUTH_ID)
                        user.shouldNotBeNull()
                        user.emailVerified shouldBe true
                        user.firstName shouldBe TEST_FIRST_NAME
                        user.name shouldBe TEST_LAST_NAME
                        user.picture shouldBe TEST_AVATAR_URL
                        user.username shouldBe "sso.user"
                        user.roles shouldBe listOf("user")
                    }
                }
            }

            When("two people whose emails start the same way sign in with Google") {
                Then("both have a profile, the second under another username") {
                    withWebhook { send ->
                        send(googleSignInEvent("INSERT", TEST_CONFIRMED_AT, id = "11111111-aaaa", email = "alex@company.example")) shouldHaveStatus OK
                        send(googleSignInEvent("INSERT", TEST_CONFIRMED_AT, id = "22222222-bbbb", email = "alex@mail.example")) shouldHaveStatus OK

                        userFinder.findUserById("11111111-aaaa")?.username shouldBe "alex"
                        userFinder.findUserById("22222222-bbbb")?.username shouldBe "alex-22222222"
                    }
                }
            }

            listOf("INSERT", "UPDATE").forEach { type ->
                When("an $type event cannot be saved, because its email is another user's") {
                    Then("it should return 500, and store nothing") {
                        withWebhook { send ->
                            send(googleSignInEvent("INSERT", TEST_CONFIRMED_AT, id = "11111111-aaaa")) shouldHaveStatus OK

                            val response = send(googleSignInEvent(type, TEST_CONFIRMED_AT, id = "22222222-bbbb"))

                            response shouldHaveStatus InternalServerError
                            response.bodyAsText() shouldBe "The user could not be saved"
                            userFinder.findUserById("22222222-bbbb") shouldBe null
                        }
                    }
                }
            }

            When("a Supabase event with standard email provider is received") {
                Then("it should ignore the event and return 200 OK without modifying MongoDB") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val emailPayload = SupabaseWebhookPayload(
                            type = "UPDATE",
                            table = "users",
                            schema = "auth",
                            record = SupabaseAuthRecord(
                                id = TEST_AUTH_ID,
                                email = TEST_EMAIL,
                                rawAppMetaData = mapOf(
                                    "provider" to JsonPrimitive("email")
                                )
                            )
                        )

                        val response = client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, VALID_SECRET)
                            contentType(Json)
                            setBody(emailPayload)
                        }

                        response shouldHaveStatus OK
                        response.bodyAsText() shouldBe "Ignoring non-SSO event"

                        val nonExistentUser = userFinder.findUserByEmail(email(TEST_EMAIL))
                        nonExistentUser shouldBe null
                    }
                }
            }

            listOf(
                Triple("followed the mailed link", emailAccountUpdate(TEST_MAILED_AT, TEST_CONFIRMED_AT), true),
                Triple("was mailed a link and has not followed it", emailAccountUpdate(TEST_MAILED_AT, null), false),
                Triple("was confirmed without a mail", emailAccountUpdate(null, TEST_CONFIRMED_AT), false),
            ).forEach { (case, event, verified) ->
                When("the owner of an account made by email $case") {
                    Then("the stored user has emailVerified = $verified, and nothing else of it changes") {
                        testApplication {
                            val client = createHttpClientForTesting()
                            environment {
                                config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                            }
                            application {
                                dependencies.provide { mongoDatabase }
                                dependencies.provide { mongoUserCommandRepository }
                                dependencies.provide<UserFinder> { userFinder }

                                configureContext()
                                configureUserApiRouting()
                            }
                            mongoUserCommandRepository.saveUser(
                                UserEntity(
                                    userId = TEST_AUTH_ID, email = email(TEST_EMAIL), username = "reader", roles = listOf("user")
                                )
                            )
                            val users = mongoDatabase.getCollection<Document>("users")
                            val before = users.find(eq("authUserId", TEST_AUTH_ID)).first()

                            // Twice: the auth server sends the whole account again at every later login.
                            repeat(2) {
                                client.post(WEBHOOK_PATH) {
                                    header(SECRET_HEADER, VALID_SECRET)
                                    contentType(Json)
                                    setBody(event)
                                } shouldHaveStatus OK
                            }

                            val after = users.find(eq("authUserId", TEST_AUTH_ID)).first()
                            after shouldBe Document(before).append("emailVerified", verified)
                        }
                    }
                }
            }

            When("an email is confirmed for an account the book API does not hold") {
                Then("it should return 500, and create no user") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, VALID_SECRET)
                            contentType(Json)
                            setBody(emailAccountUpdate(TEST_MAILED_AT, TEST_CONFIRMED_AT))
                        } shouldHaveStatus InternalServerError

                        mongoDatabase.getCollection<Document>("users").countDocuments() shouldBe 0
                    }
                }
            }

            When("a malformed body is received with valid secret") {
                Then("it should return 400 BadRequest") {
                    testApplication {
                        val client = createHttpClientForTesting()
                        environment {
                            config = createTestConfig(mongoConnectionString, "dummy-role", "dummy-secret")
                        }
                        application {
                            dependencies.provide { mongoDatabase }
                            dependencies.provide { mongoUserCommandRepository }
                            dependencies.provide<UserFinder> { userFinder }

                            configureContext()
                            configureUserApiRouting()
                        }

                        val response = client.post(WEBHOOK_PATH) {
                            header(SECRET_HEADER, VALID_SECRET)
                            contentType(Json)
                            setBody("not a valid json")
                        }

                        response shouldHaveStatus BadRequest
                    }
                }
            }
        }

        Given("an API started without a usable SUPABASE_WEBHOOK_SECRET") {
            listOf("not set" to null, "blank" to " ").forEach { (case, secret) ->
                When("the secret is $case") {
                    Then("the API refuses to start and names the variable to set") {
                        val error = shouldThrow<ApplicationConfigurationException> {
                            testApplication {
                                environment {
                                    config = createTestConfig(
                                        mongoConnectionString, "dummy-role", "dummy-secret", webhookSecret = secret
                                    )
                                }
                                application {
                                    dependencies.provide { mongoDatabase }
                                    dependencies.provide { mongoUserCommandRepository }
                                    dependencies.provide<UserFinder> { userFinder }

                                    configureContext()
                                    configureUserApiRouting()
                                }
                                startApplication()
                            }
                        }
                        error.message shouldContain "SUPABASE_WEBHOOK_SECRET"
                    }
                }
            }
        }
    }
}
