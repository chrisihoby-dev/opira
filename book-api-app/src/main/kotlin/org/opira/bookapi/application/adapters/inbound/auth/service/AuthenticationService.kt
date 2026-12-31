package org.opira.bookapi.application.adapters.inbound.auth.service

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.user.application.ports.inbound.auth.RevokeTokenUseCase
import org.opira.user.application.ports.inbound.auth.UserSignupUseCase
import org.opira.user.application.ports.inbound.auth.UserUpdateUseCase
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenError
import org.opira.user.domain.core.RevokeTokenSuccess
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.toUpdateCommand

private const val EVENT_INSERT = "INSERT"
private const val EVENT_UPDATE = "UPDATE"
private const val DEFAULT_ROLE = "user"
private const val ERROR_MISSING_TOKEN = "Missing or invalid authorization token"

/**
 * Service for registering and authenticating user clients.
 */
class AuthenticationService(
    private val userSignupUseCase: UserSignupUseCase,
    private val userUpdateUseCase: UserUpdateUseCase,
    private val revokeTokenUseCase: RevokeTokenUseCase,
) {

    /**
     * Registers a new client given a [registrationPayload].
     *
     * On validation errors returns an [ApiFieldError] with HTTP 400 code;
     * on success returns an [ApiSignupSuccess], which says whether the email must still be confirmed.
     */
    suspend fun signUpClient(registrationPayload: RegistrationPayload): ApiSingleResponse {
        (val username, val email, val password) = registrationPayload
        val userRegistrationResponse = userSignupUseCase(
            StandardSignupCommand(username = username, email = email, roles = listOf(DEFAULT_ROLE), password = password)
        )
        return when (userRegistrationResponse) {
            is SignupError -> ApiFieldError(
                code = BadRequest.value,
                errorMessages = userRegistrationResponse.messageErrors,
                fieldErrors = userRegistrationResponse.fieldErrors.mapKeys { it.key.name.lowercase() }
            )

            is SignupSuccess -> ApiSignupSuccess(
                successMessage = "Client created successfully",
                emailConfirmationRequired = userRegistrationResponse.emailConfirmationRequired
            )
        }
    }

    /**
     * Revokes a user's active session token.
     *
     * Returns an [ApiError] if token or user ID is missing or if revocation fails;
     * otherwise returns an [ApiSuccess].
     */
    suspend fun revokeUserToken(token: String?, userId: String?, exp: Long): ApiSingleResponse {
        if (token.isNullOrBlank() || userId.isNullOrBlank()) {
            return ApiError(BadRequest.value, listOf(ERROR_MISSING_TOKEN))
        }

        val command = RevokeTokenCommand(
            token = token,
            userId = userId,
            expiresAtEpochSeconds = exp
        )

        return when (val response = revokeTokenUseCase(command)) {
            is RevokeTokenSuccess -> ApiSuccess(response.message)
            is RevokeTokenError -> ApiError(BadRequest.value, response.errors)
        }
    }

    /**
     * Applies an event the auth server sent about the [account] of a user who signs in through a provider. Returns `false`
     * when the user could not be saved; an event with nothing to save is not a failure.
     */
    suspend fun processAuthSync(eventType: String, account: AuthAccount): Boolean =
        when (eventType) {
            EVENT_INSERT -> userSignupUseCase(account.toSignupCommand()) is SignupSuccess
            EVENT_UPDATE -> userUpdateUseCase(account.toUpdateCommand()) is UserUpdateSuccess
            else -> true
        }

    /** Records that the owner of an account made by email confirmed the address. Returns `false` when it could not be saved. */
    suspend fun recordConfirmedEmail(userId: String): Boolean =
        userUpdateUseCase(ConfirmEmailCommand(userId)) is UserUpdateSuccess
}

private fun AuthAccount.toSignupCommand() = SsoSignupCommand(
    id = userId,
    email = email,
    roles = roles ?: listOf(DEFAULT_ROLE),
    firstName = firstName,
    lastName = lastName,
    picture = picture,
    emailVerified = emailVerified,
)
