package org.opira.user.application.usecase.auth

import arrow.core.Nel
import arrow.core.NonEmptyList
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.Raise
import arrow.core.raise.catch
import arrow.core.raise.context.accumulate
import arrow.core.raise.context.ensureNotNull
import arrow.core.raise.context.raise
import arrow.core.raise.fold
import arrow.resilience.saga
import arrow.resilience.transact
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.UserAuthSyncer
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationException
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserEntity.Companion.validate
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateResponse
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.StandardUpdateUserCommand
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.toUserEntity

context(
    userFinder: UserFinder,
    persistUser: UserSaver,
    syncUserAuth: UserAuthSyncer,
    emailUniquenessChecker: EmailUniquenessChecker,
    usernameUniquenessChecker: UsernameUniquenessChecker
)
suspend fun standardUpdateUser(
    command: StandardUpdateUserCommand
): UserUpdateResponse =
    fold(
        block = {
            val oldUser = fetchOldUser(command.userId)

            val mergedData = StandardUpdateUserCommand(
                userId = oldUser.userId.orEmpty(),
                username = command.username?.takeIf { it.isNotBlank() } ?: oldUser.username,
                email = command.email?.takeIf { it.isNotBlank() } ?: oldUser.email,
                lastName = command.lastName?.takeIf { it.isNotBlank() } ?: oldUser.lastName,
                firstName = command.firstName?.takeIf { it.isNotBlank() } ?: oldUser.firstName,
                phoneNumber = command.phoneNumber?.takeIf { it.isNotBlank() } ?: oldUser.phoneNumber,
                address = command.address?.takeIf { it.isNotBlank() } ?: oldUser.address,
                picture = command.picture?.takeIf { it.isNotBlank() } ?: oldUser.picture,
                roles = command.roles ?: oldUser.roles
            )

            val userEntity = validateUser(mergedData, oldUser)

            catch({
                saga {
                    saga({
                        persistUser(userEntity).handleResult()
                    }) {
                        persistUser(oldUser)
                    }

                    saga({
                        syncUserAuth(userEntity).handleResult()
                    }) { }
                }.transact()

                UserUpdateSuccess(userEntity)
            }) {
                when (it) {
                    is RegistrationException -> UserUpdateError(
                        messageErrors = it.registrationError.messageErrors,
                        fieldErrors = it.registrationError.fieldErrors
                    )

                    else -> UserUpdateError(listOf(it.message.orEmpty()))
                }
            }
        },
        recover = { domainErrors ->
            UserUpdateError(
                messageErrors = domainErrors.map { it.message },
                fieldErrors = domainErrors.groupBy({ it.source }, { it.message })
            )
        },
        transform = { it }
    )

context(
    userFinder: UserFinder,
    persistUser: UserSaver,
    syncUserAuth: UserAuthSyncer,
    emailUniquenessChecker: EmailUniquenessChecker,
    usernameUniquenessChecker: UsernameUniquenessChecker
)
suspend fun updateUser(
    command: StandardUpdateUserCommand
): UserUpdateResponse = standardUpdateUser(
    userFinder = userFinder,
    persistUser = persistUser,
    syncUserAuth = syncUserAuth,
    emailUniquenessChecker = emailUniquenessChecker,
    usernameUniquenessChecker = usernameUniquenessChecker,
    command = command
)

context(
    userFinder: UserFinder,
    persistUser: UserSaver
)
suspend fun ssoUpdateUser(
    command: SsoUpdateUserCommand
): UserUpdateResponse =
    fold(
        block = {
            val oldUser = fetchOldUser(command.userId)

            val mergedUser = UserEntity(
                userId = oldUser.userId,
                username = command.username?.takeIf { it.isNotBlank() } ?: oldUser.username,
                email = command.email?.takeIf { it.isNotBlank() } ?: oldUser.email,
                lastName = command.lastName?.takeIf { it.isNotBlank() } ?: oldUser.lastName,
                firstName = command.firstName?.takeIf { it.isNotBlank() } ?: oldUser.firstName,
                phoneNumber = command.phoneNumber?.takeIf { it.isNotBlank() } ?: oldUser.phoneNumber,
                address = command.address?.takeIf { it.isNotBlank() } ?: oldUser.address,
                picture = command.picture?.takeIf { it.isNotBlank() } ?: oldUser.picture,
                roles = command.roles ?: oldUser.roles
            )

            catch({
                val result = persistUser(mergedUser)
                result.handleResult()
                UserUpdateSuccess(mergedUser)
            }) {
                when (it) {
                    is RegistrationException -> UserUpdateError(
                        messageErrors = it.registrationError.messageErrors,
                        fieldErrors = it.registrationError.fieldErrors
                    )

                    else -> UserUpdateError(listOf(it.message.orEmpty()))
                }
            }
        },
        recover = { domainErrors ->
            UserUpdateError(
                messageErrors = domainErrors.map { it.message },
                fieldErrors = domainErrors.groupBy({ it.source }, { it.message })
            )
        },
        transform = { it }
    )

@OptIn(ExperimentalRaiseAccumulateApi::class)
context(_: Raise<Nel<DomainError>>, emailUniquenessChecker: EmailUniquenessChecker, usernameUniquenessChecker: UsernameUniquenessChecker)
private suspend fun validateUser(command: StandardUpdateUserCommand, oldUser: UserEntity): UserEntity =
    accumulate {
        val validUser = validate(command)

        validateEmailUniqueness(
            newValue = command.email,
            oldValue = oldUser.email,
            message = "User with email ${command.email} already exists",
            uniquenessChecker = emailUniquenessChecker
        )

        validateUsernameUniqueness(
            newValue = command.username,
            oldValue = oldUser.username,
            message = "User with user name ${command.username} already exists",
            uniquenessChecker = usernameUniquenessChecker
        )

        validUser
    }

context(_: Raise<Nel<DomainError>>, userFinder: UserFinder)
private suspend fun fetchOldUser(userId: String?): UserEntity {
    ensureNotNull(userId) {
        NonEmptyList(
            DomainError(
                "User id is required for update",
                UserFieldErrorSource.GENERIC
            ), emptyList()
        )
    }
    return userFinder.findUserById(userId)?.toUserEntity()
        ?: raise(NonEmptyList(DomainError("User with id $userId not found", UserFieldErrorSource.GENERIC), emptyList()))
}

private fun RegistrationResponse.handleResult() {
    if (this is RegistrationError) {
        throw RegistrationException(this)
    }
}
