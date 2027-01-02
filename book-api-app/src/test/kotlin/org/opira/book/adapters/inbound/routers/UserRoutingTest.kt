package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.common.ExperimentalKotest
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureUserApiRouting
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoNotificationRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserCommandRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoUserFinder
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.AdminUpdateUserPayload
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchErrorDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchPagedResponse
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.common.notifications.Notification
import org.opira.common.notifier.MessageType
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.expiredAccessToken
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserSaved
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

@OptIn(ExperimentalKotest::class, ExperimentalCoroutinesApi::class)
class UserRoutingTest : BehaviorSpec({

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
    val mongoUserFinder = MongoUserFinder(mongoDatabase)
    val notificationsCollection = mongoDatabase.getCollection<MongoNotification>("notifications")
    val signupSuccessFn: SignupHandler = { _, _, _, _ -> SignupSuccess("09012019", email("iaikoAdryel@gmail.com")) }

    // This matches withSubject("some-subject") in TestUtils.accessToken
    val testAuthUserId = "some-subject"

    val storedRoles = listOf("admin", "user")

    val initialMongoUser = MongoUser(
        username = "old_username",
        email = "old@mail.com",
        firstName = "OldFirst",
        lastName = "OldLast",
        profilePicture = null,
        authUserId = testAuthUserId,
        createdAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        lastLoginDate = Instant.parse("2025-02-28T16:59:03.563Z"),
        updatedAt = Instant.parse("2025-02-28T16:59:03.563Z"),
        emailVerified = true,
        lastIp = null,
        phoneNumber = "111",
        address = "Old Address",
        roles = storedRoles
    )

    beforeEach {
        mongoUserCommandRepository.insertClient(initialMongoUser)
    }
    afterEach {
        mongoUserCommandRepository.deleteAll()
        notificationsCollection.drop()
    }

    Given("the User update route") {

        // Written by hand: UpdateProfilePayload has no email, but any client can still send one.
        val updatePayload = """
            {
                "username": "new_username",
                "email": "someone-else@mail.com",
                "firstName": "NewFirst",
                "lastName": "NewLast",
                "phoneNumber": "999",
                "address": "New Address"
            }
        """.trimIndent()

        When("the update is successful in both primary and secondary storages") {
            val mockSupabase = mockk<SupabaseAuthRepository>()
            coEvery { mockSupabase.saveUser(any()) } returns UserSaved

            Then("it should return 200 OK and update MongoDB, but never move the account to another email") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val response = clientTest.put("/users/update") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                        setBody(updatePayload)
                    }

                    response shouldHaveStatus OK
                    val updatedUser = mongoUserFinder.findUserById(testAuthUserId)
                    updatedUser?.username shouldBe "new_username"
                    updatedUser?.email shouldBe email("old@mail.com")
                    coVerify(exactly = 1) { mockSupabase.saveUser(match { it.email == email("old@mail.com") }) }
                    updatedUser?.address shouldBe "New Address"
                }
            }
        }

        When("an admin moves the account to another email") {
            val mockSupabase = mockk<SupabaseAuthRepository>()
            coEvery { mockSupabase.saveUser(any()) } returns UserSaved

            Then("it should be stored and passed to the auth server: that is the one way left to change it") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val response = clientTest.put("/admin/users/$testAuthUserId") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                        setBody(updatePayload)
                    }

                    response shouldHaveStatus OK
                    mongoUserFinder.findUserById(testAuthUserId)?.email shouldBe email("someone-else@mail.com")
                    coVerify(exactly = 1) { mockSupabase.saveUser(match { it.email == email("someone-else@mail.com") }) }
                }
            }
        }

        When("an admin opens a user, changes only the phone number and saves the roles as they were read") {
            val mockSupabase = mockk<SupabaseAuthRepository>()
            coEvery { mockSupabase.saveUser(any()) } returns UserSaved

            Then("the user should keep their roles") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val openedUser = clientTest.get("/users/by-id/$testAuthUserId") {
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }.body<UserDto>()

                    val response = clientTest.put("/admin/users/$testAuthUserId") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                        setBody(AdminUpdateUserPayload(phoneNumber = "222", roles = openedUser.roles))
                    }

                    response shouldHaveStatus OK
                    val savedUser = mongoUserFinder.findUserById(testAuthUserId)
                    savedUser?.phoneNumber shouldBe "222"
                    savedUser?.roles shouldBe storedRoles
                }
            }
        }

        When("the primary update succeeds but secondary storage fails") {
            val mockSupabase = mockk<SupabaseAuthRepository>()
            coEvery { mockSupabase.saveUser(any()) } returns RegistrationError(listOf("Supabase Down"))

            Then("it should return 400 and rollback the changes in MongoDB") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        dependencies.provide { mockSupabase }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val response = clientTest.put("/users/update") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                        setBody(updatePayload)
                    }

                    response shouldHaveStatus BadRequest
                    val responseBody = response.body<ApiFieldError>()
                    responseBody.errorMessages shouldBe listOf("Supabase Down")

                    // Verify Rollback in MongoDB
                    val rolledBackUser = mongoUserFinder.findUserById(testAuthUserId)
                    rolledBackUser?.username shouldBe "old_username"
                    rolledBackUser?.email shouldBe email("old@mail.com")
                    rolledBackUser?.address shouldBe "Old Address"
                }
            }
        }
    }

    Given("find user block") {

        When("id does not exist") {
            Then("it should return 404") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-id/123") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<ApiError>()
                    responseBody.shouldNotBeNull()
                    responseBody.code shouldBe 404
                    responseBody.errorMessages.firstOrNull() shouldBe "User with id '123' not found"

                    response shouldHaveStatus NotFound
                }
            }
        }

        When("user exists") {
            Then("it should return 200") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-id/$testAuthUserId") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<UserDto>()

                    responseBody.shouldNotBeNull()
                    responseBody.email shouldBe "old@mail.com"
                    responseBody.userId shouldBe testAuthUserId
                    responseBody.roles shouldBe storedRoles

                    response shouldHaveStatus OK
                }
            }
        }

        When("a non-admin user attempts to access another user's profile by ID (BOLA / IDOR)") {
            Then("it should return 403 Forbidden") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-id/$testAuthUserId") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $regularUserAccessToken")
                        }
                    }
                    response shouldHaveStatus Forbidden
                    val responseBody = response.body<ApiError>()
                    responseBody.shouldNotBeNull()
                    responseBody.code shouldBe 403
                    responseBody.errorMessages.firstOrNull() shouldBe "Forbidden: you cannot access another user's profile"
                }
            }
        }

        When("token is expired") {
            Then("it should return 401") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-id/$testAuthUserId") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $expiredAccessToken")
                        }
                    }
                    val responseBody = response.body<ApiError>()
                    responseBody.shouldNotBeNull()
                    responseBody.code shouldBe 401
                    responseBody.errorMessages.firstOrNull() shouldBe "Token is not valid or has expired"

                    response shouldHaveStatus Unauthorized
                }
            }
        }
    }

    Given("find user by mail block") {

        When("user does not exist (mail search)") {
            Then("it should return 404") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-email/unknown@example.com") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<ApiError>()
                    responseBody.shouldNotBeNull()
                    responseBody.code shouldBe 404
                    responseBody.errorMessages.firstOrNull() shouldBe "User with email 'unknown@example.com' not found"

                    response shouldHaveStatus NotFound
                }
            }
        }

        When("user exists (mail search)") {
            Then("it should return 200") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val mail = "old@mail.com"
                    val response = clientTest.get("/users/by-email/$mail") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<UserDto>()

                    responseBody.shouldNotBeNull()
                    responseBody.email shouldBe mail
                    responseBody.roles shouldBe storedRoles

                    response shouldHaveStatus OK
                }
            }
        }

        When("a non-admin user queries another user by mail") {
            Then("it should return a safe public profile omitting sensitive PII") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val mail = "old@mail.com"
                    val response = clientTest.get("/users/by-email/$mail") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $regularUserAccessToken")
                        }
                    }
                    response shouldHaveStatus OK
                    val responseBody = response.body<UserDto>()
                    responseBody.shouldNotBeNull()
                    responseBody.username shouldBe "old_username"
                    responseBody.email shouldBe null
                    responseBody.phoneNumber shouldBe null
                    responseBody.address shouldBe null
                    responseBody.roles.shouldBeEmpty()
                }
            }
        }
    }

    Given("find user by username block") {

        When("user does not exist (username search)") {
            Then("it should return 404") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/by-username/unknown-user") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<ApiError>()
                    responseBody.shouldNotBeNull()
                    responseBody.code shouldBe 404
                    responseBody.errorMessages.firstOrNull() shouldBe "User with username 'unknown-user' not found"

                    response shouldHaveStatus NotFound
                }
            }
        }

        When("user exists (username search)") {
            Then("it should return 200") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val userName = "old_username"
                    val response = clientTest.get("/users/by-username/$userName") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<UserDto>()

                    responseBody.shouldNotBeNull()
                    responseBody.username shouldBe userName
                    responseBody.roles shouldBe storedRoles

                    response shouldHaveStatus OK
                }
            }
        }

        When("a non-admin user queries another user by username") {
            Then("it should return a safe public profile omitting sensitive PII") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val userName = "old_username"
                    val response = clientTest.get("/users/by-username/$userName") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $regularUserAccessToken")
                        }
                    }
                    response shouldHaveStatus OK
                    val responseBody = response.body<UserDto>()
                    responseBody.shouldNotBeNull()
                    responseBody.username shouldBe userName
                    responseBody.email shouldBe null
                    responseBody.phoneNumber shouldBe null
                    responseBody.address shouldBe null
                    responseBody.roles.shouldBeEmpty()
                }
            }
        }
    }

    Given("search users block") {

        When("search succeeds") {
            Then("it should return 200 with paginated results") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/search?term=old&page=0&size=10") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<UserSearchPagedResponse>()

                    responseBody.shouldNotBeNull()
                    responseBody.items.size shouldBe 1
                    responseBody.items.first().username shouldBe "old_username"

                    response shouldHaveStatus OK
                }
            }
        }

        When("a database error occurs") {
            // We use a mock here to simulate an exception being thrown by UserSearcher
            val failingSearcher = UserSearcher { _, _, _ ->
                throw IOException(
                "DB offline"
            )
            }
            Then("it should return 500") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn, userSearcher = failingSearcher)
                        configureUserApiRouting()
                    }
                    val response = clientTest.get("/users/search?term=old") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }
                    val responseBody = response.body<UserSearchErrorDto>()

                    responseBody.shouldNotBeNull()
                    responseBody.message shouldBe "An unexpected error occurred while searching for users"

                    response shouldHaveStatus InternalServerError
                }
            }
        }
    }

    Given("the Notification History endpoints") {
        val notificationRepository = MongoNotificationRepository(mongoDatabase, "this-instance")

        When("fetching notification history") {
            Then("it should return paginated sorted notifications") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    // Insert some notifications in database
                    val notif1 = Notification(
                        id = "notif-1",
                        text = "Notification 1",
                        type = MessageType.INFO,
                        timestamp = Instant.parse("2026-05-27T10:00:00Z"),
                        isRead = false,
                        route = "/books",
                        targetId = "book-1"
                    )
                    val notif2 = Notification(
                        id = "notif-2",
                        text = "Notification 2",
                        type = MessageType.WARNING,
                        timestamp = Instant.parse("2026-05-27T11:00:00Z"),
                        isRead = true,
                        route = null,
                        targetId = null
                    )

                    notificationRepository.saveNotification(testAuthUserId, notif1)
                    notificationRepository.saveNotification(testAuthUserId, notif2)

                    val response = clientTest.get("/users/notifications?page=0&size=10") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }

                    response shouldHaveStatus OK
                    val list = response.body<List<Notification>>()
                    list.size shouldBe 2
                    // Sorted descending by timestamp, so notif2 (11:00) should be first
                    list[0].id shouldBe "notif-2"
                    list[0].text shouldBe "Notification 2"
                    list[0].type shouldBe MessageType.WARNING
                    list[0].isRead shouldBe true

                    list[1].id shouldBe "notif-1"
                    list[1].text shouldBe "Notification 1"
                    list[1].type shouldBe MessageType.INFO
                    list[1].isRead shouldBe false
                    list[1].route shouldBe "/books"
                    list[1].targetId shouldBe "book-1"
                }
            }
        }

        When("marking a specific notification as read") {
            Then("it should update the status to read") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val notif = Notification(
                        id = "notif-unread",
                        text = "Unread",
                        type = MessageType.INFO,
                        timestamp = Clock.System.now(),
                        isRead = false
                    )
                    notificationRepository.saveNotification(testAuthUserId, notif)

                    val response = clientTest.put("/users/notifications/notif-unread/read") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }

                    response shouldHaveStatus OK
                    response.body<String>() shouldBe "Notification marked as read"

                    val updatedList = notificationRepository.getNotifications(testAuthUserId)
                    updatedList.size shouldBe 1
                    updatedList.first().isRead shouldBe true
                }
            }
        }

        When("marking all notifications as read") {
            Then("it should set all to read") {
                testApplication {
                    val clientTest = createHttpClientForTesting()
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoDatabase }
                        dependencies.provide { mongoUserCommandRepository }
                        configureContext(signupHandler = signupSuccessFn)
                        configureUserApiRouting()
                    }

                    val notif1 = Notification(
                        id = "notif-1",
                        text = "Unread 1",
                        type = MessageType.INFO,
                        timestamp = Clock.System.now(),
                        isRead = false
                    )
                    val notif2 = Notification(
                        id = "notif-2",
                        text = "Unread 2",
                        type = MessageType.INFO,
                        timestamp = Clock.System.now(),
                        isRead = false
                    )
                    notificationRepository.saveNotification(testAuthUserId, notif1)
                    notificationRepository.saveNotification(testAuthUserId, notif2)

                    val response = clientTest.put("/users/notifications/read-all") {
                        contentType(Json)
                        headers {
                            append(Authorization, "Bearer $accessToken")
                        }
                    }

                    response shouldHaveStatus OK
                    response.body<String>() shouldBe "All notifications marked as read"

                    val updatedList = notificationRepository.getNotifications(testAuthUserId)
                    updatedList.size shouldBe 2
                    updatedList.all { it.isRead } shouldBe true
                }
            }
        }
    }
})
