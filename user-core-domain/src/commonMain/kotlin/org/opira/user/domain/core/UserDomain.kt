package org.opira.user.domain.core

import arrow.core.NonEmptyList
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.RaiseAccumulate
import arrow.core.raise.context.ensureNotNullOrAccumulate
import arrow.core.raise.context.ensureOrAccumulate

data class UserValidationConfig(
    val validateUsername: Boolean = true,
    val validateEmail: Boolean = true,
    val validateUserId: Boolean = true,
    val validateLastName: Boolean = true,
    val validateFirstName: Boolean = true,
    val validatePhoneNumber: Boolean = true,
    val validateAddress: Boolean = true,
    val validatePicture: Boolean = false,
)

const val DEFAULT_USER_ROLE = "user"
const val ADMIN_ROLE = "admin"

/** The shortest password of an account. The auth server has the same rule, but only its refusal: the forms need the words. */
const val MIN_PASSWORD_LENGTH = 6

/** How much of a user's id ends the username of [SsoUserSync.usernameIfTaken]: the first group of a UUID. */
private const val USERNAME_ID_LENGTH = 8

sealed interface SignupCommand

data class StandardSignupCommand(
    val email: String? = null,
    val username: String? = null,
    val password: String? = null,
    val roles: List<String> = listOf(DEFAULT_USER_ROLE),
) : SignupCommand

data class SsoSignupCommand(
    val id: String,
    val email: Email,
    val firstName: String? = null,
    val lastName: String? = null,
    val picture: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
    val roles: List<String> = listOf("user"),
    /** Whether the auth server has confirmed the email (its `email_confirmed_at` is set). */
    val emailVerified: Boolean = false,
) : SignupCommand

sealed interface UpdateUserCommand

data class StandardUpdateUserCommand(
    val userId: String? = null,
    val username: String? = null,
    val email: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
    val picture: String? = null,
    val roles: List<String>? = null,
) : UpdateUserCommand

data class SsoUpdateUserCommand(
    val userId: String? = null,
    val username: String? = null,
    val email: Email? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
    val picture: String? = null,
    val roles: List<String>? = null,
    /** Whether the auth server has confirmed the email (its `email_confirmed_at` is set). */
    val emailVerified: Boolean = false,
) : UpdateUserCommand

/** The owner of an account made by email followed the link mailed to them, so the address is theirs. */
data class ConfirmEmailCommand(val userId: String) : UpdateUserCommand

/**
 * What one auth-server event says about a user who signs in through a provider such as Google, for the book API's
 * copy of that user. The auth server sends several events for one sign-in, at nearly the same moment and in no set
 * order, so each is applied on its own terms: a field left null is not in the event and keeps the stored value,
 * [usernameIfNew], [usernameIfTaken] and [rolesIfNew] are used only when the event creates the user, and [emailVerified]
 * can make the user verified but never undoes it (an older event that still says "not confirmed" may be handled last).
 *
 * The provider's name and picture only fill a gap: [firstNameIfNone] and [lastNameIfNone] are used when the user has
 * neither a first nor a last name, [pictureIfNone] when they have no picture. The provider sends its own again at each
 * sign-in and after each profile update, so anything else would undo what the user chose here.
 */
data class SsoUserSync(
    val userId: String,
    val email: Email,
    val emailVerified: Boolean,
    val rolesIfNew: List<String> = listOf(DEFAULT_USER_ROLE),
    val username: String? = null,
    val roles: List<String>? = null,
    val firstNameIfNone: String? = null,
    val lastNameIfNone: String? = null,
    val pictureIfNone: String? = null,
    val phoneNumber: String? = null,
    val address: String? = null,
) {
    /** The username of a new user: what their email has before the @. */
    val usernameIfNew: String get() = email.value.substringBefore("@")

    /**
     * The username of a new user when [usernameIfNew] is another user's: the same one, followed by the start of the user's
     * id. The auth server's ids are random, so two people with the same name before the @ get different ones, and every
     * event of a sign-in gives the same one.
     */
    val usernameIfTaken: String get() = "$usernameIfNew-${userId.take(USERNAME_ID_LENGTH)}"
}

data class RevokeTokenCommand(
    val token: String,
    val userId: String,
    val expiresAtEpochSeconds: Long,
)

sealed interface RevokeTokenResponse

data class RevokeTokenSuccess(
    val message: String = "Token revoked successfully"
) : RevokeTokenResponse

data class RevokeTokenError(
    val errors: List<String>
) : RevokeTokenResponse


data class UserEntity(
    val username: String?, val email: Email,
    val userId: String?, val roles: List<String>,
    val lastName: String? = null, val firstName: String? = null,
    val phoneNumber: String? = null, val address: String? = null,
    val picture: String? = null,
) {
    companion object {
        /**
         * The user [command] describes. Every mistake is reported, not only the first. An email that is blank is always one,
         * because there is no user without an email; its form counts only when [config] asks for it.
         */
        @OptIn(ExperimentalRaiseAccumulateApi::class)
        context(_: RaiseAccumulate<DomainError>)
        fun validate(
            command: StandardUpdateUserCommand,
            config: UserValidationConfig = UserValidationConfig(),
        ): UserEntity {
            validateField(
                config.validateUsername,
                command.username,
                UserFieldErrorSource.USERNAME,
                "User name cannot be null, empty or blank"
            )
            val email by validEmail(command.email, checkForm = config.validateEmail)
            validateField(
                config.validateUserId,
                command.userId,
                UserFieldErrorSource.GENERIC,
                "User id cannot be null, empty or blank"
            )
            validateField(
                config.validateLastName,
                command.lastName,
                UserFieldErrorSource.LASTNAME,
                "Last name cannot be null, empty or blank"
            )
            validateField(
                config.validateFirstName,
                command.firstName,
                UserFieldErrorSource.FIRSTNAME,
                "First name cannot be null, empty or blank"
            )
            validateField(
                config.validatePhoneNumber,
                command.phoneNumber,
                UserFieldErrorSource.PHONE_NUMBER,
                "Phone number cannot be null, empty or blank"
            )
            validateField(
                config.validateAddress,
                command.address,
                UserFieldErrorSource.ADDRESS,
                "Address cannot be null, empty or blank"
            )
            validateField(
                config.validatePicture,
                command.picture,
                UserFieldErrorSource.PICTURE,
                "Picture cannot be null, empty or blank"
            )
            return UserEntity(
                username = command.username,
                email = email,
                userId = command.userId,
                roles = command.roles.orEmpty(),
                lastName = command.lastName,
                firstName = command.firstName,
                phoneNumber = command.phoneNumber,
                address = command.address,
                picture = command.picture,
            )
        }

        @OptIn(ExperimentalRaiseAccumulateApi::class)
        context(_: RaiseAccumulate<DomainError>)
        fun validate(
            command: StandardSignupCommand,
        ): UserEntity {
            validateField(
                true,
                command.username,
                UserFieldErrorSource.USERNAME,
                "User name cannot be null, empty or blank"
            )
            validateField(
                true,
                command.password,
                UserFieldErrorSource.PASSWORD,
                "Password must be at least $MIN_PASSWORD_LENGTH characters"
            ) { it.orEmpty().length >= MIN_PASSWORD_LENGTH }
            val email by validEmail(command.email, checkForm = true)
            return UserEntity(
                username = command.username,
                email = email,
                userId = null,
                roles = command.roles,
            )
        }

        /** The email that was [typed]. A mistake is kept with the others, and raised when the email is read. */
        @OptIn(ExperimentalRaiseAccumulateApi::class)
        context(_: RaiseAccumulate<DomainError>)
        private fun validEmail(typed: String?, checkForm: Boolean): RaiseAccumulate.Value<Email> =
            ensureNotNullOrAccumulate(Email.of(typed)?.takeIf { !checkForm || isValidEmail(it.value) }) {
                DomainError("Invalid email format", UserFieldErrorSource.EMAIL)
            }

        @OptIn(ExperimentalRaiseAccumulateApi::class)
        context(_: RaiseAccumulate<DomainError>)
        private fun validateField(
            enabled: Boolean,
            value: String?,
            source: UserFieldErrorSource,
            message: String,
            predicate: (String?) -> Boolean = ::isTextFilled,
        ) {
            if (enabled) {
                ensureOrAccumulate(predicate(value)) {
                    DomainError(message, source)
                }
            }
        }


    }
}

private val EMAIL_FORM = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$")

/**
 * Whether [email] looks like an address, to catch a slip where someone types it. Only the confirmation mail proves that it
 * exists. A domain without a dot is accepted on purpose: `admin@localhost` is a real address on a local installation.
 */
fun isValidEmail(email: String?): Boolean = email?.matches(EMAIL_FORM) == true

fun isTextFilled(value: String?): Boolean = !value.isNullOrBlank()


fun domainErrorsToSignupErrors(domainErrors: NonEmptyList<DomainError>): SignupError {
    val messages = domainErrors.all.map { it.message }
    val fieldErrors = domainErrors.all
        .groupBy({ it.source }, { it.message })

    return SignupError(messages, fieldErrors)
}


