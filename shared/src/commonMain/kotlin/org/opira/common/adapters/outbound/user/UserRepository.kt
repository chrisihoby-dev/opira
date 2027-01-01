package org.opira.common.adapters.outbound.user

import arrow.core.raise.catch
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.client.plugins.resources.post
import io.ktor.client.plugins.resources.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.ApiSignupSuccess
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserNotificationSettingsDto
import org.opira.common.adapters.outbound.user.dtos.toDomain
import org.opira.common.adapters.outbound.user.dtos.toUser
import org.opira.common.adapters.outbound.user.dtos.toUserEntity
import org.opira.common.routes.AuthRoute.Logout
import org.opira.common.routes.AuthRoute.MailCheck
import org.opira.common.routes.AuthRoute.UserSignup
import org.opira.common.routes.AuthRoute.UsernameCheck
import org.opira.common.routes.UserRoute.GetUserById
import org.opira.common.routes.UserRoute.UpdateNotificationSettings
import org.opira.common.routes.UserRoute.UpdateUser
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.SearchResponse
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResponse
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.UserFieldErrorSource.ADDRESS
import org.opira.user.domain.core.UserFieldErrorSource.EMAIL
import org.opira.user.domain.core.UserFieldErrorSource.FIRSTNAME
import org.opira.user.domain.core.UserFieldErrorSource.GENERIC
import org.opira.user.domain.core.UserFieldErrorSource.LASTNAME
import org.opira.user.domain.core.UserFieldErrorSource.PASSWORD
import org.opira.user.domain.core.UserFieldErrorSource.PHONE_NUMBER
import org.opira.user.domain.core.UserFieldErrorSource.USERNAME
import org.opira.user.domain.core.UserRegistration
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateResponse
import org.opira.user.domain.core.UserUpdateSuccess

/**
 * Adapter responsible for user registration, profile updates, and availability checks against the backend.
 *
 * It uses two [HttpClient] instances:
 * - [publicHttpClient] for public auth endpoints (e.g., mail/username checks)
 * - [securedHttpClient] for authenticated operations (e.g., user creation, profile updates)
 */
class UserRepository(
    private val publicHttpClient: HttpClient,
    private val securedHttpClient: HttpClient,
) {

    /**
     * Verifies whether the provided [email] is already registered.
     */
    suspend fun doesEmailExist(email: Email): UniquenessCheckResponse {
        val response = catch({ publicHttpClient.get(MailCheck(email = email.value)).body<ApiSingleResponse>() }) {
            return UniquenessCheckError(it.message ?: "Network error while checking email")
        }
        return response.toUniquenessCheck()
    }

    /**
     * Verifies whether the provided [username] is already taken.
     */
    suspend fun doesUsernameExist(username: String): UniquenessCheckResponse {
        val response = catch({ publicHttpClient.get(UsernameCheck(username = username)).body<ApiSingleResponse>() }) {
            return UniquenessCheckError(it.message ?: "Network error while checking username")
        }
        return response.toUniquenessCheck()
    }

    /**
     * Creates a new user.
     *
     * On success returns the same [UserRegistration], saying whether its email must still be confirmed; on failure
     * returns [RegistrationError] containing backend error messages.
     */
    suspend fun signUpUser(user: UserRegistration): RegistrationResponse {
        val response = catch({
            securedHttpClient.post(UserSignup()) {
                contentType(Json)
                setBody(
                    RegistrationPayload(
                        username = user.username,
                        email = user.email.value,
                        userId = user.userId,
                        password = user.password
                    )
                )
            }.body<ApiSingleResponse>()
        }) { return RegistrationError(listOf(it.message ?: "Network error during signup")) }
        return when (response) {
            is ApiError -> RegistrationError(response.errorMessages)
            is ApiFieldError -> RegistrationError(
                messageErrors = response.errorMessages,
                fieldErrors = response.fieldErrors.mapKeys { (key, _) -> mapFieldErrorKey(key) }
            )

            is ApiSignupSuccess -> user.copy(emailConfirmationRequired = response.emailConfirmationRequired)
            else -> user
        }
    }

    /**
     * Retrieves a user by unique identifier.
     */
    suspend fun getUserById(userId: String): SearchResponse {
        val response = catch({ securedHttpClient.get(GetUserById(userId = userId)).body<ApiSingleResponse>() }) {
            return SearchInfraError(it.message ?: "Network error during user fetch")
        }
        return when (response) {
            is UserDto -> response.toUser()
            is ApiError -> if (response.code == HttpStatusCode.NotFound.value) {
                IdNotFound
            } else {
                SearchInfraError(response.errorMessages.joinToString())
            }

            else -> SearchInfraError("Unexpected response type from backend")
        }
    }

    /**
     * Updates the authenticated user's profile.
     */
    suspend fun updateUser(payload: UpdateProfilePayload): UserUpdateResponse {
        val response = catch({
            securedHttpClient.put(UpdateUser()) {
                contentType(Json)
                setBody(payload)
            }.body<ApiSingleResponse>()
        }) { return UserUpdateError(listOf(it.message ?: "Network error during profile update")) }
        return mapToUpdateResponse(response)
    }

    /**
     * Updates the authenticated user's notification settings (FCM token, push enabled).
     */
    suspend fun updateNotificationSettings(payload: UpdateNotificationSettingsPayload): NotificationSettingsResponse {
        val settings = catch({
            securedHttpClient.put(UpdateNotificationSettings()) {
                contentType(Json)
                setBody(payload)
            }.body<UserNotificationSettingsDto>()
        }) {
            return NotificationSettingsError(
                it.message ?: "Network error during settings update",
                NotificationErrorSource.GENERIC
            )
        }
        return NotificationSettingsSuccess(settings.toDomain())
    }

    /**
     * Notifies the backend to revoke the current session token.
     *
     * @return true if the revocation was acknowledged, false otherwise.
     */
    suspend fun logout(): Boolean =
        catch({ securedHttpClient.post(Logout()).status.isSuccess() }) { false }

    /** Only a 404 says that the name is free. Any other error, such as too many checks (429), leaves it unknown. */
    private fun ApiSingleResponse.toUniquenessCheck(): UniquenessCheckResponse = when {
        this !is ApiError -> UniquenessCheckResult(exists = true)
        code == HttpStatusCode.NotFound.value -> UniquenessCheckResult(exists = false)
        else -> UniquenessCheckError(
            message = errorMessages.joinToString("\n"),
            tooManyChecks = code == HttpStatusCode.TooManyRequests.value,
        )
    }

    private fun mapToUpdateResponse(response: ApiSingleResponse): UserUpdateResponse =
        when (response) {
            is UserDto -> response.toUserEntity()?.let(::UserUpdateSuccess)
                ?: UserUpdateError(listOf("The backend answered with a user without an email"))
            is ApiError -> UserUpdateError(response.errorMessages)
            is ApiFieldError -> UserUpdateError(
                messageErrors = response.errorMessages,
                fieldErrors = response.fieldErrors.mapKeys { (key, _) -> mapFieldErrorKey(key) }
            )

            else -> UserUpdateError(listOf("Unexpected response type from backend"))
        }

    private fun mapFieldErrorKey(key: String): UserFieldErrorSource =
        when (key.lowercase()) {
            "username" -> USERNAME
            "email" -> EMAIL
            "password" -> PASSWORD
            "firstname" -> FIRSTNAME
            "lastname" -> LASTNAME
            "phone_number" -> PHONE_NUMBER
            "address" -> ADDRESS
            else -> GENERIC
        }

}
