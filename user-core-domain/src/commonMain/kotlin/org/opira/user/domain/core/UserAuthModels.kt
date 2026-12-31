package org.opira.user.domain.core

sealed interface RegistrationResponse
sealed interface SignupBaseResponse
sealed interface LoginResponse
sealed interface LoginCommand

data class StandardLoginCommand(
    val email: String,
    val password: String
) : LoginCommand

data class SsoLoginCommand(
    val provider: OAuthProviderType
) : LoginCommand

enum class OAuthProviderType { GOOGLE }
data class UserRegistration(
    val username: String? = null,
    val name: String? = null,
    val firstName: String? = null,
    val email: String,
    val userId: String? = null,
    val roles: List<String> = emptyList(),
    val password: String? = null,
    /** The backend accepted the sign-up, but the account opens only once its email is confirmed. */
    val emailConfirmationRequired: Boolean = false,
) : RegistrationResponse

data class RegistrationError(
    val messageErrors: List<String>,
    val fieldErrors: Map<UserFieldErrorSource, List<String>> = emptyMap()
) : RegistrationResponse

data class SignupSuccess(
    val userId: String,
    val email: String,
    /** The account opens only once its owner follows the link mailed to [email]. */
    val emailConfirmationRequired: Boolean = false,
) : SignupBaseResponse

enum class UserFieldErrorSource { USERNAME, EMAIL, PASSWORD, LASTNAME, FIRSTNAME, PHONE_NUMBER, ADDRESS, PICTURE, GENERIC }

data class SignupError(
    val messageErrors: List<String>,
    val fieldErrors: Map<UserFieldErrorSource, List<String>> = emptyMap()
) : SignupBaseResponse

data class LoginSuccess(val message: String) : LoginResponse

enum class LoginErrorSource { EMAIL, PASSWORD, BOTH, GENERIC, NETWORK_ERROR }

data class LoginError(
    val messageErrors: List<String>,
    val source: LoginErrorSource = LoginErrorSource.BOTH
) : LoginResponse

sealed interface UniquenessCheckResponse
data class UniquenessCheckResult(val exists: Boolean) : UniquenessCheckResponse
data class UniquenessCheckError(
    val message: String,
    /** The check was refused because there were too many; [message] then says so in words meant for the user. */
    val tooManyChecks: Boolean = false,
) : UniquenessCheckResponse

sealed interface UserUpdateResponse

data class UserUpdateSuccess(val user: UserEntity) : UserUpdateResponse

data class UserUpdateError(
    val messageErrors: List<String>,
    val fieldErrors: Map<UserFieldErrorSource, List<String>> = emptyMap()
) : UserUpdateResponse

data class BootstrapAdminCommand(
    val email: String,
    val password: String,
    val username: String = "admin"
)

sealed interface BootstrapAdminResponse

data class BootstrapAdminCreated(
    val userId: String,
    val email: String,
    val username: String
) : BootstrapAdminResponse

/**
 * The admin was stored, but the auth server refused or could not be reached, so it has **no auth account**: nobody can
 * log in as it. [userId] is a made-up local id, and [reason] is what the auth server said.
 */
data class BootstrapAdminCreatedWithoutAuthAccount(
    val userId: String,
    val email: String,
    val username: String,
    val reason: String
) : BootstrapAdminResponse

/**
 * The admin is in the database, but the auth server has no account with its [userId], so nobody can log in as it: the
 * two stores are out of step (for example a new auth database beside an older database of users).
 */
data class BootstrapAdminExistsWithoutAuthAccount(
    val email: String,
    val userId: String?
) : BootstrapAdminResponse

data class BootstrapAdminAlreadyExists(
    val email: String
) : BootstrapAdminResponse

/**
 * An account that is not an admin already has the configured [email] or [username]. Nothing was changed: neither the email
 * nor the username proves that this account is the operator's, so a start never gives it the admin role.
 */
data class BootstrapAdminRefused(
    val email: String,
    val username: String
) : BootstrapAdminResponse

data object BootstrapAdminSkipped : BootstrapAdminResponse

data class BootstrapAdminError(
    val message: String
) : BootstrapAdminResponse
