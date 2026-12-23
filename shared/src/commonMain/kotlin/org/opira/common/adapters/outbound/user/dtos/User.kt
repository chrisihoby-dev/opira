package org.opira.common.adapters.outbound.user.dtos

import kotlinx.serialization.Serializable
import org.opira.common.utils.ApiSingleResponseSerializer
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserEntity

/**
 * Polymorphic transport type returned by user endpoints.
 *
 * Serialized/deserialized via [ApiSingleResponseSerializer] which inspects the JSON
 * to decide among [UserDto], [ApiError], or [ApiSuccess].
 */
@Serializable(with = ApiSingleResponseSerializer::class)
sealed interface ApiSingleResponse

/**
 * Payload used to register a new user.
 *
 * @property username desired username
 * @property email user email
 * @property password plaintext password as captured by the client
 * @property userId optional identifier when provided by identity provider
 */
@Serializable
data class RegistrationPayload(
    val username: String?,
    val email: String?,
    val password: String?,
    val userId: String? = null,
)

/**
 * Transport DTO describing a user as returned by the backend.
 *
 * Most fields are optional to support partial updates and tolerant reads.
 */
@Serializable
data class UserDto(
    val createdAt: String? = null,
    val email: String? = null,
    val emailVerified: Boolean = false,
    val firstName: String? = null,
    val lastIp: String? = null,
    val lastLogin: String? = null,
    val name: String? = null,
    val username: String? = null,
    val picture: String? = null,
    val updatedAt: String? = null,
    val userId: String? = null,
    val roles: List<String> = emptyList(),
    val phoneNumber: String? = null,
    val address: String? = null,
) : ApiSingleResponse

/**
 * Returns a public profile view of the user, omitting sensitive PII.
 */
fun UserDto.toSafePublicProfile(): UserDto = copy(
    email = null,
    phoneNumber = null,
    address = null,
    lastIp = null,
    roles = emptyList()
)

fun UserDto.toUser(): User = User(
    createdAt = createdAt,
    email = email,
    emailVerified = emailVerified,
    firstName = firstName,
    lastIp = lastIp,
    lastLogin = lastLogin,
    name = name,
    username = username,
    picture = picture,
    updatedAt = updatedAt,
    userId = userId,
    roles = roles,
    phoneNumber = phoneNumber,
    address = address
)

fun UserDto.toUserEntity(): UserEntity = UserEntity(
    username = username,
    email = email.orEmpty(),
    userId = userId,
    roles = roles,
    lastName = name,
    firstName = firstName,
    phoneNumber = phoneNumber,
    address = address,
    picture = picture,
)

/**
 * Payload used by a user to update their own profile.
 * Roles are intentionally excluded to prevent privilege escalation, and so is the email: the account would move to an
 * address nobody proved is theirs, and the owner of that address would land in it at their first Google sign-in.
 */
@Serializable
data class UpdateProfilePayload(
    val username: String? = null,
    val lastName: String? = null,
    val firstName: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
    val picture: String? = null
)

/**
 * Payload used by an admin to update a user's details, including sensitive fields like roles.
 */
@Serializable
data class AdminUpdateUserPayload(
    val username: String? = null,
    val email: String? = null,
    val lastName: String? = null,
    val firstName: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
    val roles: List<String>? = null,
    val picture: String? = null
)

/**
 * Error payload carrying an HTTP-like code and a list of messages.
 */
@Serializable
data class ApiError(val code: Int, val errorMessages: List<String>) : ApiSingleResponse

/**
 * Error payload carrying an HTTP-like code, a list of messages and field-specific errors.
 */
@Serializable
data class ApiFieldError(
    val code: Int,
    val errorMessages: List<String>,
    val fieldErrors: Map<String, List<String>> = emptyMap()
) : ApiSingleResponse

/**
 * Success payload containing a human-readable message.
 */
@Serializable
data class ApiSuccess(val successMessage: String) : ApiSingleResponse

/**
 * Answer to an accepted sign-up. With [emailConfirmationRequired], the account opens only once its owner follows the
 * link mailed to them. A client that knows only [ApiSuccess] can read it as one.
 */
@Serializable
data class ApiSignupSuccess(
    val successMessage: String,
    val emailConfirmationRequired: Boolean,
) : ApiSingleResponse
