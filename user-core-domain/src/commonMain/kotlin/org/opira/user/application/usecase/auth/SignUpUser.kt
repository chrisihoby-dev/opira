package org.opira.user.application.usecase.auth


import arrow.core.Nel
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.Raise
import arrow.core.raise.catch
import arrow.core.raise.context.accumulate
import arrow.core.raise.fold
import arrow.resilience.Saga
import arrow.resilience.saga
import arrow.resilience.transact
import org.opira.user.application.ports.outbound.auth.AuthRegistrationPorts
import org.opira.user.application.ports.outbound.auth.UserStoragePorts
import org.opira.user.application.ports.outbound.auth.UserUniquenessPorts
import org.opira.user.domain.core.DEFAULT_USER_ROLE
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationException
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
            handleUserRegistration(
                user = userEntity,
                password = safeCommand.password,
            ).transact()
        }) {
            when (it) {
                is RegistrationException -> SignupError(
                    messageErrors = it.registrationError.messageErrors,
                    fieldErrors = it.registrationError.fieldErrors
                )
                else -> SignupError(listOf(it.message.orEmpty()))
            }
        }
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
            val result = storage.saver(userEntity)
            if (result is RegistrationError) {
                throw RegistrationException(result)
            }
            SignupSuccess(userId = command.id, email = command.email)
        }) {
            when (it) {
                is RegistrationException -> SignupError(
                    messageErrors = it.registrationError.messageErrors,
                    fieldErrors = it.registrationError.fieldErrors
                )
                else -> SignupError(listOf(it.message.orEmpty()))
            }
        }
    }, ::domainErrorsToSignupErrors) { it }

context(storage: UserStoragePorts, auth: AuthRegistrationPorts)
fun handleUserRegistration(
    user: UserEntity,
    password: String?,
): Saga<SignupBaseResponse> = saga {
    val signupResponse: SignupBaseResponse = saga({
        auth.handler(
            email = user.email,
            username = user.username.orEmpty(),
            password = password.orEmpty(),
            roles = user.roles
        )
    }) { if (it is SignupSuccess) auth.canceler(it.userId) }
    if (signupResponse is SignupSuccess) {
        // This step only saves the user, or throws to run the compensation above; its value is not needed.
        val _ = saga({
            when (
                val result = storage.saver(
                    user.copy(
                        userId = signupResponse.userId,
                        email = signupResponse.email,
                    )
                )
            ) {
                is UserEntity -> signupResponse
                is RegistrationError -> throw RegistrationException(result)
                else -> signupResponse
            }
        }) { }
    }

    signupResponse

}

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
