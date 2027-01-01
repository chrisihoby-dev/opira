package org.opira.user.application.usecase.auth


import arrow.core.Nel
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.Raise
import arrow.core.raise.catch
import arrow.core.raise.context.accumulate
import arrow.core.raise.context.accumulating
import arrow.core.raise.context.raise
import arrow.core.raise.fold
import arrow.resilience.saga
import arrow.resilience.transact
import co.touchlab.kermit.Logger
import org.opira.user.application.ports.outbound.auth.AuthRegistrationPorts
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.application.ports.outbound.auth.UserUniquenessPorts
import org.opira.user.domain.core.DEFAULT_USER_ROLE
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserEntity.Companion.validate
import org.opira.user.domain.core.domainErrorsToSignupErrors

private val logger = Logger.withTag("SignUpUser")

context(
    uniqueness: UserUniquenessPorts,
    saveUser: UserSaver,
    auth: AuthRegistrationPorts
)
suspend fun standardSignUp(
    command: StandardSignupCommand,
): SignupBaseResponse =
    fold({
        val safeCommand = command.copy(roles = listOf(DEFAULT_USER_ROLE))
        val userEntity = createUserWithValidation(command = safeCommand)
        catch({
            fold(
                block = { handleUserRegistration(user = userEntity, password = safeCommand.password) },
                recover = { error: RegistrationError -> error.toSignupError() },
                transform = { it },
            )
        }) { failure -> signUpFailed(failure) }
    }, ::domainErrorsToSignupErrors) { it }

/**
 * Stores the user an auth-server INSERT event describes. The account already exists on the auth server, so there is
 * no saga to run. The same sign-in's UPDATE events can be handled first and may have stored the user already, so the
 * INSERT goes through the same sync as they do: its roles count only if it creates the user (see [SsoUserSync]).
 */
context(syncSsoUser: SsoUserSyncer)
suspend fun ssoSignUp(
    command: SsoSignupCommand,
): SignupBaseResponse =
    catch({
        syncSsoUser(
            SsoUserSync(
                userId = command.id,
                email = command.email,
                emailVerified = command.emailVerified,
                rolesIfNew = command.roles,
                firstNameIfNone = command.firstName?.takeIf(String::isNotBlank),
                lastNameIfNone = command.lastName?.takeIf(String::isNotBlank),
                pictureIfNone = command.picture?.takeIf(String::isNotBlank),
                phoneNumber = command.phoneNumber?.takeIf(String::isNotBlank),
                address = command.address?.takeIf(String::isNotBlank),
            )
        )
        SignupSuccess(userId = command.id, email = command.email)
    }) { failure -> signUpFailed(failure) }

/** The cause goes to the log only: a database error names the internal server, and anyone can sign up. */
private fun signUpFailed(cause: Throwable): SignupError {
    logger.e(cause) { "A sign-up failed" }
    return SignupError(listOf("The account could not be created. Try again later."))
}

/**
 * Creates the account on the auth server, then stores the user. When storing is refused, the step raises the
 * [RegistrationError] and `transact` deletes the account it created before the error reaches the caller.
 */
context(_: Raise<RegistrationError>, saveUser: UserSaver, auth: AuthRegistrationPorts)
suspend fun handleUserRegistration(
    user: UserEntity,
    password: String?,
): SignupBaseResponse = saga {
    val signupResponse: SignupBaseResponse = saga({
        auth.handler(
            email = user.email,
            username = user.username.orEmpty(),
            password = password.orEmpty(),
            roles = user.roles
        )
    }) { if (it is SignupSuccess) auth.canceler(it.userId) }
    if (signupResponse is SignupSuccess) {
        saga({
            val result = saveUser(
                user.copy(
                    userId = signupResponse.userId,
                    email = signupResponse.email,
                )
            )
            if (result is RegistrationError) raise(result)
        }) { }
    }

    signupResponse
}.transact()

private fun RegistrationError.toSignupError() = SignupError(messageErrors = messageErrors, fieldErrors = fieldErrors)

@OptIn(ExperimentalRaiseAccumulateApi::class)
context(_: Raise<Nel<DomainError>>, uniqueness: UserUniquenessPorts)
private suspend fun createUserWithValidation(
    command: StandardSignupCommand,
): UserEntity =
    accumulate {
        // Read last: a wrong email stops there, once every other mistake is known.
        val validUser by accumulating { validate(command = command) }

        validateEmailUniqueness(
            newValue = Email.of(command.email),
            oldValue = null,
            message = "User with email ${command.email} already exists",
            uniquenessChecker = uniqueness.emailChecker
        )

        validateUsernameUniqueness(
            newValue = command.username,
            oldValue = null,
            message = "User with user name ${command.username} already exists",
            uniquenessChecker = uniqueness.usernameChecker
        )

        validUser
    }
