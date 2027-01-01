package org.opira.book.adapters.inbound.service

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.user.application.ports.inbound.auth.RevokeTokenUseCase
import org.opira.user.application.ports.inbound.auth.UserSignupUseCase
import org.opira.user.application.ports.inbound.auth.UserUpdateUseCase
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenError
import org.opira.user.domain.core.RevokeTokenResponse
import org.opira.user.domain.core.RevokeTokenSuccess
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.StandardSignupCommand

private const val HTTP_BAD_REQUEST = 400
private const val TEST_EXP = 1710000000L
private const val TEST_TOKEN = "valid.jwt.token"
private const val TEST_USER_ID = "user-123"
private const val SUCCESS_MESSAGE = "Token revoked successfully"
private const val ERROR_MESSAGE = "Revocation failed"

class AuthenticationServiceTest : BehaviorSpec({

    val dummySignupUseCase = UserSignupUseCase { error("Not needed for revoke token test") }
    val dummyUpdateUseCase = UserUpdateUseCase { error("Not needed for revoke token test") }

    Given("an AuthenticationService configured with RevokeTokenUseCase") {
        var lastCommand: RevokeTokenCommand? = null
        var revokeResponse: RevokeTokenResponse = RevokeTokenSuccess(SUCCESS_MESSAGE)

        val revokeTokenUseCase = RevokeTokenUseCase { command ->
            lastCommand = command
            revokeResponse
        }

        val service = AuthenticationService(
            userSignupUseCase = dummySignupUseCase,
            userUpdateUseCase = dummyUpdateUseCase,
            revokeTokenUseCase = revokeTokenUseCase
        )

        When("revokeUserToken is called with a null or blank token") {
            val response = service.revokeUserToken(token = "", userId = TEST_USER_ID, exp = TEST_EXP)

            Then("it returns an ApiError with HTTP 400") {
                response.shouldBeInstanceOf<ApiError>()
                response.code shouldBe HTTP_BAD_REQUEST
                response.errorMessages shouldBe listOf("Missing or invalid authorization token")
            }
        }

        When("revokeUserToken is called with a null or blank userId") {
            val response = service.revokeUserToken(token = TEST_TOKEN, userId = "   ", exp = TEST_EXP)

            Then("it returns an ApiError with HTTP 400") {
                response.shouldBeInstanceOf<ApiError>()
                response.code shouldBe HTTP_BAD_REQUEST
                response.errorMessages shouldBe listOf("Missing or invalid authorization token")
            }
        }

        When("revokeUserToken is called with valid parameters and the usecase succeeds") {
            revokeResponse = RevokeTokenSuccess(SUCCESS_MESSAGE)
            val response = service.revokeUserToken(token = TEST_TOKEN, userId = TEST_USER_ID, exp = TEST_EXP)

            Then("it delegates to the usecase and returns ApiSuccess") {
                lastCommand?.token shouldBe TEST_TOKEN
                lastCommand?.userId shouldBe TEST_USER_ID
                lastCommand?.expiresAtEpochSeconds shouldBe TEST_EXP

                response.shouldBeInstanceOf<ApiSuccess>()
                response.successMessage shouldBe SUCCESS_MESSAGE
            }
        }

        When("revokeUserToken is called and the usecase returns an error") {
            revokeResponse = RevokeTokenError(listOf(ERROR_MESSAGE))
            val response = service.revokeUserToken(token = TEST_TOKEN, userId = TEST_USER_ID, exp = TEST_EXP)

            Then("it returns an ApiError with HTTP 400 and the error message") {
                response.shouldBeInstanceOf<ApiError>()
                response.code shouldBe HTTP_BAD_REQUEST
                response.errorMessages shouldBe listOf(ERROR_MESSAGE)
            }
        }
    }

    Given("an AuthenticationService handling sign up") {
        var capturedCommand: StandardSignupCommand? = null
        var confirmationRequired = false
        val signupUseCase = UserSignupUseCase { command ->
            if (command is StandardSignupCommand) {
                capturedCommand = command
            }
            SignupSuccess(userId = "new-id", email = email("test@example.com"), emailConfirmationRequired = confirmationRequired)
        }
        val dummyUpdate = UserUpdateUseCase { error("Not needed") }
        val dummyRevoke = RevokeTokenUseCase { error("Not needed") }
        val service = AuthenticationService(signupUseCase, dummyUpdate, dummyRevoke)
        val signupPayload = RegistrationPayload(
            username = "testuser",
            email = "test@example.com",
            password = "password123",
            userId = "new-id"
        )

        When("signUpClient is called with a RegistrationPayload") {
            val response = service.signUpClient(signupPayload)

            Then("it forces role to be 'user' and says that nothing is left to confirm") {
                response shouldBe ApiSignupSuccess("Client created successfully", emailConfirmationRequired = false)
                capturedCommand?.roles shouldBe listOf("user")
            }
        }

        When("the auth server wants the email confirmed") {
            confirmationRequired = true
            val response = service.signUpClient(signupPayload)

            Then("the client is told so") {
                response shouldBe ApiSignupSuccess("Client created successfully", emailConfirmationRequired = true)
            }
        }
    }
})
