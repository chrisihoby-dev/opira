package org.opira.user.application.usecase.auth


import arrow.core.Nel
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.Raise
import arrow.core.raise.catch
import arrow.core.raise.context.accumulate
import arrow.core.raise.context.raise
import arrow.core.raise.fold
import arrow.resilience.saga
import arrow.resilience.transact
import org.opira.user.application.ports.outbound.auth.AuthRegistrationPorts
import org.opira.user.application.ports.outbound.auth.UserStoragePorts
import org.opira.user.application.ports.outbound.auth.UserUniquenessPorts
import org.opira.user.domain.core.DEFAULT_USER_ROLE
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserEntity.Companion.validate
import org.opira.user.domain.core.domainErrorsToSignupErrors

context(
    uniqueness: UserUniquenessPorts,
    storage: UserStoragePorts,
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
        }) { failure -> SignupError(listOf(failure.message.orEmpty())) }
    }, ::domainErrorsToSignupErrors) { it }

context(storage: UserStoragePorts)
suspend fun ssoSignUp(
    command: SsoSignupCommand,
): SignupBaseResponse =
    fold({
        val userEntity = UserEntity(
            userId = command.id,
            email = command.email,
            username = command.email.substringBefore("@"),
            roles = command.roles,
            firstName = command.firstName,
            lastName = command.lastName,
            picture = command.picture,
            phoneNumber = command.phoneNumber,
            address = command.address
        )

        // For SSO, we skip the IdP Saga and just upsert the user to Mongo directly.
        catch({
            when (val result = storage.saver(userEntity)) {
                is RegistrationError -> result.toSignupError()
                else -> SignupSuccess(userId = command.id, email = command.email)
            }
        }) { failure -> SignupError(listOf(failure.message.orEmpty())) }
    }, ::domainErrorsToSignupErrors) { it }

/**
 * Creates the account on the auth server, then stores the user. When storing is refused, the step raises the
 * [RegistrationError] and `transact` deletes the account it created before the error reaches the caller.
 */
context(_: Raise<RegistrationError>, storage: UserStoragePorts, auth: AuthRegistrationPorts)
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
            val result = storage.saver(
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
        val validUser = validate(command = command)

        validateEmailUniqueness(
            newValue = command.email,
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
