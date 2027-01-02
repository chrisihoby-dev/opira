package org.opira.common.adapters.outbound.user

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserNotificationSettingsDto
import org.opira.common.email
import org.opira.common.module.searchApiJsonConfig
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.UserRegistration
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateSuccess
import kotlin.coroutines.cancellation.CancellationException
import org.opira.user.domain.core.SignupError

private fun encode(response: ApiSingleResponse): String =
    searchApiJsonConfig.encodeToString(ApiSingleResponse.serializer(), response)

private val USER_DTO = UserDto(
    createdAt = "2026-01-01",
    email = "alice@example.org",
    emailVerified = true,
    firstName = "Alice",
    name = "Liddell",
    username = "alice",
    picture = "https://img/a.png",
    userId = "u1",
    roles = listOf("user"),
    phoneNumber = "+33123456789",
    address = "1 Rue X",
)

private val FIELD_ERRORS = mapOf(
    "Username" to listOf("taken"),
    "EMAIL" to listOf("invalid"),
    "password" to listOf("weak"),
    "firstName" to listOf("blank"),
    "lastname" to listOf("blank"),
    "phone_number" to listOf("bad"),
    "address" to listOf("short"),
    "somethingElse" to listOf("odd"),
)

private val EXPECTED_FIELD_ERRORS = mapOf(
    UserFieldErrorSource.USERNAME to listOf("taken"),
    UserFieldErrorSource.EMAIL to listOf("invalid"),
    UserFieldErrorSource.PASSWORD to listOf("weak"),
    UserFieldErrorSource.FIRSTNAME to listOf("blank"),
    UserFieldErrorSource.LASTNAME to listOf("blank"),
    UserFieldErrorSource.PHONE_NUMBER to listOf("bad"),
    UserFieldErrorSource.ADDRESS to listOf("short"),
    UserFieldErrorSource.GENERIC to listOf("odd"),
)

private fun repositoryAnswering(response: ApiSingleResponse, status: HttpStatusCode = HttpStatusCode.OK) =
    mockApiClient { jsonAnswer(encode(response), status) }.let { UserRepository(it, it) }

private fun repositoryFailing(message: String) =
    mockApiClient { error(message) }.let { UserRepository(it, it) }

class UserRepositoryTest : BehaviorSpec({

    Given("the availability checks") {
        When("the backend knows the e-mail") {
            val result = repositoryAnswering(ApiSuccess("found")).doesEmailExist(email("alice@example.org"))

            Then("the e-mail exists") {
                result shouldBe UniquenessCheckResult(exists = true)
            }
        }

        When("the backend answers the e-mail check with an error") {
            val result = repositoryAnswering(ApiError(404, listOf("none"))).doesEmailExist(email("bob@example.org"))

            Then("the e-mail does not exist") {
                result shouldBe UniquenessCheckResult(exists = false)
            }
        }

        When("the backend refuses the checks because there were too many") {
            val repository = repositoryAnswering(ApiError(429, listOf("wait")), HttpStatusCode.TooManyRequests)

            Then("neither the e-mail nor the username is taken for free") {
                repository.doesEmailExist(email("bob@example.org")) shouldBe UniquenessCheckError("wait", tooManyChecks = true)
                repository.doesUsernameExist("bob") shouldBe UniquenessCheckError("wait", tooManyChecks = true)
            }
        }

        When("the backend fails to check") {
            val repository = repositoryAnswering(ApiError(500, listOf("broken")), HttpStatusCode.InternalServerError)

            Then("it is an error, but not a refusal") {
                repository.doesEmailExist(email("bob@example.org")) shouldBe UniquenessCheckError("broken")
            }
        }

        When("the e-mail check cannot reach the backend") {
            val result = repositoryFailing("offline").doesEmailExist(email("bob@example.org"))

            Then("the failure message is returned as a check error") {
                result shouldBe UniquenessCheckError("offline")
            }
        }

        When("the backend knows the username") {
            val result = repositoryAnswering(ApiSuccess("found")).doesUsernameExist("alice")

            Then("the username exists") {
                result shouldBe UniquenessCheckResult(exists = true)
            }
        }

        When("the backend answers the username check with an error") {
            val result = repositoryAnswering(ApiError(404, listOf("none"))).doesUsernameExist("ghost")

            Then("the username does not exist") {
                result shouldBe UniquenessCheckResult(exists = false)
            }
        }

        When("the username check cannot reach the backend") {
            val result = repositoryFailing("offline").doesUsernameExist("ghost")

            Then("the failure message is returned as a check error") {
                result shouldBe UniquenessCheckError("offline")
            }
        }
    }

    Given("a sign-up") {
        val user = UserRegistration(username = "alice", email = email("alice@example.org"), userId = "u1", password = "Secret123!")

        When("the backend accepts it") {
            var captured: HttpRequestData? = null
            val client = mockApiClient { request ->
                captured = request
                jsonAnswer(encode(ApiSuccess("created")))
            }
            val result = UserRepository(client, client).signUpUser(user)
            val request = captured
            val body = request?.body.shouldBeInstanceOf<TextContent>().text

            Then("the account is open at once") {
                result shouldBe SignupSuccess("u1", user.email)
            }

            Then("the credentials are posted to the signup route and never carry roles") {
                request.method shouldBe HttpMethod.Post
                request.url.encodedPath shouldBe "/auth/signup"
                body.contains("\"username\"") shouldBe true
                body.contains("\"email\"") shouldBe true
                body.contains("roles") shouldBe false
            }
        }

        When("the backend accepts it, but the email must be confirmed") {
            val repository = repositoryAnswering(ApiSignupSuccess("created", emailConfirmationRequired = true))
            val result = repository.signUpUser(user)
            val signup = createSignupHandler(repository)(user.email, "alice", "Secret123!", emptyList())

            Then("the repository and the sign-up handler both say so") {
                result shouldBe SignupSuccess("u1", user.email, emailConfirmationRequired = true)
                signup.shouldBeInstanceOf<SignupSuccess>().emailConfirmationRequired shouldBe true
            }
        }

        When("the backend refuses it with messages") {
            val result = repositoryAnswering(ApiError(409, listOf("exists"))).signUpUser(user)

            Then("the messages become a sign-up error") {
                result shouldBe SignupError(listOf("exists"))
            }
        }

        When("the backend refuses it with field errors") {
            val result = repositoryAnswering(ApiFieldError(400, listOf("invalid"), FIELD_ERRORS)).signUpUser(user)

            Then("each backend field name is mapped to its field source, unknown ones to generic") {
                result shouldBe SignupError(listOf("invalid"), EXPECTED_FIELD_ERRORS)
            }
        }

        When("the backend cannot be reached") {
            val result = repositoryFailing("offline").signUpUser(user)

            Then("the failure message becomes a sign-up error") {
                result shouldBe SignupError(listOf("offline"))
            }
        }
    }

    Given("a user lookup by id") {
        When("the backend returns the user") {
            var captured: HttpRequestData? = null
            val client = mockApiClient { request ->
                captured = request
                jsonAnswer(encode(USER_DTO))
            }
            val result = UserRepository(client, client).getUserById("u1")
            val path = captured?.url?.encodedPath

            Then("the by-id route is called") {
                path shouldBe "/users/by-id/u1"
            }

            Then("the transport user is mapped to the domain user") {
                val found = result.shouldBeInstanceOf<User>()
                found.userId shouldBe "u1"
                found.username shouldBe "alice"
                found.email shouldBe email("alice@example.org")
                found.emailVerified shouldBe true
                found.firstName shouldBe "Alice"
                found.name shouldBe "Liddell"
                found.roles shouldBe listOf("user")
                found.phoneNumber shouldBe "+33123456789"
                found.address shouldBe "1 Rue X"
            }
        }

        When("the backend answers 404 in the error body") {
            val result = repositoryAnswering(ApiError(404, listOf("not found")), HttpStatusCode.NotFound).getUserById("ghost")

            Then("the id is reported as not found") {
                result shouldBe IdNotFound
            }
        }

        When("the backend answers another error") {
            val result = repositoryAnswering(ApiError(500, listOf("db down", "retry"))).getUserById("u1")

            Then("an infrastructure error joins the messages") {
                result shouldBe SearchInfraError("db down, retry")
            }
        }

        When("the backend answers with a success message instead of a user") {
            val result = repositoryAnswering(ApiSuccess("ok")).getUserById("u1")

            Then("the answer is reported as unexpected") {
                result shouldBe SearchInfraError("Unexpected response type from backend")
            }
        }

        When("the backend cannot be reached") {
            val result = repositoryFailing("offline").getUserById("u1")

            Then("the failure message becomes an infrastructure error") {
                result shouldBe SearchInfraError("offline")
            }
        }
    }

    Given("a profile update") {
        val payload = UpdateProfilePayload(username = "alice2")

        When("the backend returns the updated user") {
            var captured: HttpRequestData? = null
            val client = mockApiClient { request ->
                captured = request
                jsonAnswer(encode(USER_DTO))
            }
            val result = UserRepository(client, client).updateUser(payload)
            val request = captured

            Then("the update is sent with PUT to the update route") {
                request?.method shouldBe HttpMethod.Put
                request?.url?.encodedPath shouldBe "/users/update"
            }

            Then("the returned user becomes a domain entity") {
                val entity = result.shouldBeInstanceOf<UserUpdateSuccess>().user
                entity.username shouldBe "alice"
                entity.email shouldBe email("alice@example.org")
                entity.lastName shouldBe "Liddell"
                entity.firstName shouldBe "Alice"
                entity.userId shouldBe "u1"
            }
        }

        When("the backend refuses it with messages") {
            val result = repositoryAnswering(ApiError(400, listOf("bad"))).updateUser(payload)

            Then("the messages become an update error") {
                result shouldBe UserUpdateError(listOf("bad"))
            }
        }

        When("the backend refuses it with field errors") {
            val result = repositoryAnswering(ApiFieldError(400, listOf("invalid"), FIELD_ERRORS)).updateUser(payload)

            Then("field names are mapped to field sources") {
                result shouldBe UserUpdateError(listOf("invalid"), EXPECTED_FIELD_ERRORS)
            }
        }

        When("the backend answers with a success message instead of a user") {
            val result = repositoryAnswering(ApiSuccess("ok")).updateUser(payload)

            Then("the answer is reported as unexpected") {
                result shouldBe UserUpdateError(listOf("Unexpected response type from backend"))
            }
        }

        When("the backend cannot be reached") {
            val result = repositoryFailing("offline").updateUser(payload)

            Then("the failure message becomes an update error") {
                result shouldBe UserUpdateError(listOf("offline"))
            }
        }
    }

    Given("notification settings") {
        val payload = UpdateNotificationSettingsPayload(fcmToken = "tok", isPushEnabled = true, platform = "android")

        When("the backend stores them") {
            var captured: HttpRequestData? = null
            val client = mockApiClient { request ->
                captured = request
                jsonAnswer(
                    searchApiJsonConfig.encodeToString(
                        UserNotificationSettingsDto.serializer(),
                        UserNotificationSettingsDto(userId = "u1", fcmToken = "tok", lastUpdated = 42L),
                    )
                )
            }
            val result = UserRepository(client, client).updateNotificationSettings(payload)
            val request = captured

            Then("the settings route is called with PUT") {
                request?.method shouldBe HttpMethod.Put
                request?.url?.encodedPath shouldBe "/users/notifications/settings"
            }

            Then("the stored settings come back as domain settings") {
                val settings = result.shouldBeInstanceOf<NotificationSettingsSuccess>().settings
                settings.userId shouldBe "u1"
                settings.fcmToken shouldBe "tok"
                settings.lastUpdated shouldBe 42L
            }
        }

        When("the backend cannot be reached") {
            val result = repositoryFailing("offline").updateNotificationSettings(payload)

            Then("a generic settings error carries the failure message") {
                result shouldBe NotificationSettingsError("offline", NotificationErrorSource.GENERIC)
            }
        }
    }

    Given("a logout") {
        When("the backend acknowledges it") {
            var captured: HttpRequestData? = null
            val client = mockApiClient { request ->
                captured = request
                jsonAnswer(encode(ApiSuccess("bye")))
            }
            val revoked = UserRepository(client, client).logout()
            val request = captured

            Then("the logout route is called with POST and the revocation is confirmed") {
                request?.method shouldBe HttpMethod.Post
                request?.url?.encodedPath shouldBe "/auth/logout"
                revoked shouldBe true
            }
        }

        When("the backend answers with a failure status") {
            val revoked = repositoryAnswering(ApiError(500, listOf("down")), HttpStatusCode.InternalServerError).logout()

            Then("the revocation is reported as not done") {
                revoked shouldBe false
            }
        }

        When("the backend cannot be reached") {
            val revoked = repositoryFailing("offline").logout()

            Then("the revocation is reported as not done") {
                revoked shouldBe false
            }
        }
    }

    Given("a request cancelled while it waits for the backend") {
        val repository = mockApiClient { throw CancellationException("stopped") }.let { UserRepository(it, it) }
        val calls: List<Pair<String, suspend () -> Any?>> = listOf(
            "the e-mail check" to { repository.doesEmailExist(email("bob@example.org")) },
            "the username check" to { repository.doesUsernameExist("ghost") },
            "the sign-up" to {
                repository.signUpUser(UserRegistration(username = "a", email = email("a@b.c"), userId = "u1", password = "p"))
            },
            "the user lookup" to { repository.getUserById("u1") },
            "the profile update" to { repository.updateUser(UpdateProfilePayload(username = "alice2")) },
            "the settings update" to {
                repository.updateNotificationSettings(UpdateNotificationSettingsPayload(fcmToken = "tok"))
            },
            "the logout" to { repository.logout() },
        )

        calls.forEach { (name, call) ->
            When("$name is cancelled") {
                Then("the cancellation reaches the caller instead of becoming an error result") {
                    shouldThrow<CancellationException> { call() }
                }
            }
        }
    }
})
