package org.opira.bookapi.application.adapters.inbound.auth.service

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.opira.bookapi.application.adapters.inbound.auth.dtos.SupabaseWebhookPayload
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.user.application.ports.inbound.auth.RevokeTokenUseCase
import org.opira.user.application.ports.inbound.auth.UserSignupUseCase
import org.opira.user.application.ports.inbound.auth.UserUpdateUseCase
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenError
import org.opira.user.domain.core.RevokeTokenSuccess
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.UserUpdateSuccess

private const val EVENT_INSERT = "INSERT"
private const val EVENT_UPDATE = "UPDATE"
private const val DEFAULT_ROLE = "user"
private const val FULL_NAME_KEY = "full_name"
private const val AVATAR_URL_KEY = "avatar_url"
private const val ROLES_KEY = "roles"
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
     * Processes SSO authentication sync triggered by a Supabase webhook. Returns `false` when the user could not be saved;
     * an event with nothing to save is not a failure.
     */
    suspend fun processAuthSync(payload: SupabaseWebhookPayload): Boolean =
        when (payload.type) {
            EVENT_INSERT -> processAuthInsert(payload)
            EVENT_UPDATE -> processAuthUpdate(payload)
            else -> true
        }

    /** Records that the owner of an account made by email confirmed the address. Returns `false` when it could not be saved. */
    suspend fun recordConfirmedEmail(userId: String): Boolean =
        userUpdateUseCase(ConfirmEmailCommand(userId)) is UserUpdateSuccess

    private suspend fun processAuthInsert(payload: SupabaseWebhookPayload): Boolean =
        withSsoAuthMetadata(payload) { meta ->
            val command = SsoSignupCommand(
                id = meta.userId,
                email = meta.email,
                roles = meta.roles ?: listOf(DEFAULT_ROLE),
                firstName = meta.firstName,
                lastName = meta.lastName,
                picture = meta.avatarUrl,
                emailVerified = meta.emailVerified,
            )
            userSignupUseCase(command) is SignupSuccess
        }

    private suspend fun processAuthUpdate(payload: SupabaseWebhookPayload): Boolean =
        withSsoAuthMetadata(payload) { meta ->
            val command = SsoUpdateUserCommand(
                userId = meta.userId,
                email = meta.email,
                firstName = meta.firstName,
                lastName = meta.lastName,
                picture = meta.avatarUrl,
                roles = meta.roles,
                emailVerified = meta.emailVerified,
            )
            userUpdateUseCase(command) is UserUpdateSuccess
        }

    private suspend fun withSsoAuthMetadata(
        payload: SupabaseWebhookPayload,
        save: suspend (SsoAuthMetadata) -> Boolean
    ): Boolean {
        val record = payload.record ?: return true
        val id = record.id
        val email = record.email ?: return true

        val rawUserMetaData = record.rawUserMetaData
        val fullName = rawUserMetaData?.get(FULL_NAME_KEY)?.jsonPrimitive?.content.orEmpty()
        val avatarUrl = rawUserMetaData?.get(AVATAR_URL_KEY)?.jsonPrimitive?.content

        val nameParts = fullName.trim().split("\\s+".toRegex())
        val firstName = nameParts.firstOrNull()
        val lastName = if (nameParts.size > 1) nameParts.drop(1).joinToString(" ") else null

        val appMetaData = record.rawAppMetaData
        val roles = appMetaData?.get(ROLES_KEY)?.jsonArray?.map { it.jsonPrimitive.content }

        return save(
            SsoAuthMetadata(
                userId = id,
                email = email,
                firstName = firstName,
                lastName = lastName,
                avatarUrl = avatarUrl,
                roles = roles,
                emailVerified = !record.emailConfirmedAt.isNullOrBlank(),
            )
        )
    }
}

private data class SsoAuthMetadata(
    val userId: String,
    val email: String,
    val firstName: String?,
    val lastName: String?,
    val avatarUrl: String?,
    val roles: List<String>?,
    val emailVerified: Boolean,
)
