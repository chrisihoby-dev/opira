package org.opira.user.application.usecase.auth

import arrow.core.Nel
import arrow.core.NonEmptyList
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.Raise
import arrow.core.raise.catch
import arrow.core.raise.context.accumulate
import arrow.core.raise.context.accumulating
import arrow.core.raise.context.ensureNotNull
import arrow.core.raise.context.raise
import arrow.core.raise.fold
import arrow.resilience.saga
import arrow.resilience.transact
import co.touchlab.kermit.Logger
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.UserAuthSyncer
import org.opira.user.application.ports.outbound.auth.UserByIdFinder
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.DomainError
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserEntity.Companion.validate
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateResponse
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.UserValidationConfig
import org.opira.user.domain.core.StandardUpdateUserCommand
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.toUserEntity

context(
    findUserById: UserByIdFinder,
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
                email = command.email?.takeIf { it.isNotBlank() } ?: oldUser.email.value,
                lastName = command.lastName?.takeIf { it.isNotBlank() } ?: oldUser.lastName,
                firstName = command.firstName?.takeIf { it.isNotBlank() } ?: oldUser.firstName,
                phoneNumber = command.phoneNumber?.takeIf { it.isNotBlank() } ?: oldUser.phoneNumber,
                address = command.address?.takeIf { it.isNotBlank() } ?: oldUser.address,
                picture = command.picture?.takeIf { it.isNotBlank() } ?: oldUser.picture,
                roles = command.roles ?: oldUser.roles
            )

            val userEntity = validateUser(mergedData, oldUser)

            catch({
                fold(
                    block = {
                        saga {
                            saga({
                                persistUser(userEntity).orRaise()
                            }) {
                                putBack(oldUser)
                            }

                            saga({
                                syncUserAuth(userEntity).orRaise()
                            }) { }
                        }.transact()

                        UserUpdateSuccess(userEntity)
                    },
                    recover = { error: RegistrationError -> error.toUserUpdateError() },
                    transform = { it },
                )
            }) { failure -> updateFailed(failure) }
        },
        recover = { domainErrors ->
            UserUpdateError(
                messageErrors = domainErrors.map { it.message },
                fieldErrors = domainErrors.groupBy({ it.source }, { it.message })
            )
        },
        transform = { it }
    )

/**
 * Stores what an auth-server UPDATE event says about an SSO user. One sign-in sends several of these at nearly the
 * same moment, some of them before its INSERT is handled, so an event for a user not stored yet creates it. Only the
 * fields the event carries change, and the provider's name and picture only fill a gap: what the user chose stays (see
 * [SsoUserSync]).
 */
context(syncSsoUser: SsoUserSyncer)
suspend fun ssoUpdateUser(
    command: SsoUpdateUserCommand
): UserUpdateResponse =
    fold(
        block = {
            val sync = ssoUserSync(command)
            catch({ UserUpdateSuccess(syncSsoUser(sync)) }) { failure -> updateFailed(failure) }
        },
        recover = { domainErrors ->
            UserUpdateError(
                messageErrors = domainErrors.map { it.message },
                fieldErrors = domainErrors.groupBy({ it.source }, { it.message })
            )
        },
        transform = { it }
    )

/** Records a confirmed email. Nothing else of the user changes, and a user that is not stored is not created. */
context(markEmailVerified: EmailVerificationMarker)
suspend fun confirmEmail(
    command: ConfirmEmailCommand
): UserUpdateResponse =
    catch({
        markEmailVerified(command.userId)?.let(::UserUpdateSuccess)
            ?: UserUpdateError(listOf("User with id ${command.userId} not found"))
    }) { failure -> updateFailed(failure) }

@OptIn(ExperimentalRaiseAccumulateApi::class)
context(_: Raise<Nel<DomainError>>, emailUniquenessChecker: EmailUniquenessChecker, usernameUniquenessChecker: UsernameUniquenessChecker)
private suspend fun validateUser(command: StandardUpdateUserCommand, oldUser: UserEntity): UserEntity =
    accumulate {
        val email = Email.of(command.email)
        // An email that does not change is not checked again: a provider such as Google gives addresses the form refuses.
        // Read last: a wrong email stops there, once every other mistake is known.
        val validUser by accumulating { validate(command, UserValidationConfig(validateEmail = email != oldUser.email)) }

        validateEmailUniqueness(
            newValue = email,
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

context(_: Raise<Nel<DomainError>>)
private fun ssoUserSync(command: SsoUpdateUserCommand): SsoUserSync {
    val userId = ensureNotNull(command.userId?.takeIf(String::isNotBlank)) {
        NonEmptyList(DomainError("User id is required for update", UserFieldErrorSource.GENERIC), emptyList())
    }
    val email = ensureNotNull(command.email) {
        NonEmptyList(DomainError("Email is required to store an SSO user", UserFieldErrorSource.EMAIL), emptyList())
    }
    return SsoUserSync(
        userId = userId,
        email = email,
        emailVerified = command.emailVerified,
        username = command.username?.takeIf(String::isNotBlank),
        roles = command.roles,
        firstNameIfNone = command.firstName?.takeIf(String::isNotBlank),
        lastNameIfNone = command.lastName?.takeIf(String::isNotBlank),
        pictureIfNone = command.picture?.takeIf(String::isNotBlank),
        phoneNumber = command.phoneNumber?.takeIf(String::isNotBlank),
        address = command.address?.takeIf(String::isNotBlank),
    )
}

context(_: Raise<Nel<DomainError>>, findUserById: UserByIdFinder)
private suspend fun fetchOldUser(userId: String?): UserEntity {
    ensureNotNull(userId) {
        NonEmptyList(
            DomainError(
                "User id is required for update",
                UserFieldErrorSource.GENERIC
            ), emptyList()
        )
    }
    val stored = ensureNotNull(findUserById(userId)) {
        NonEmptyList(DomainError("User with id $userId not found", UserFieldErrorSource.GENERIC), emptyList())
    }
    return ensureNotNull(stored.toUserEntity()) {
        NonEmptyList(DomainError("User with id $userId has no email", UserFieldErrorSource.EMAIL), emptyList())
    }
}

/** Raises a refused save, so the saga runs the undo actions of the steps already done. */
context(_: Raise<RegistrationError>)
private fun RegistrationResponse.orRaise() {
    if (this is RegistrationError) raise(this)
}

/**
 * The undo of the stored update: puts [oldUser] back. A failed undo leaves the stored profile ahead of the auth server
 * and cannot be retried here, so it is logged for an operator rather than dropped.
 */
context(persistUser: UserSaver)
private suspend fun putBack(oldUser: UserEntity) {
    val restored = catch({ persistUser(oldUser) }) { failure -> RegistrationError(listOf(failure.message.orEmpty())) }
    if (restored is RegistrationError) {
        logger.e { "Could not put back user ${oldUser.userId} after a failed update: ${restored.messageErrors}" }
    }
}

/** The cause goes to the log only: a database error names the internal server. */
private fun updateFailed(cause: Throwable): UserUpdateError {
    logger.e(cause) { "A profile update failed" }
    return UserUpdateError(listOf("The profile could not be saved. Try again later."))
}

private fun RegistrationError.toUserUpdateError() = UserUpdateError(messageErrors = messageErrors, fieldErrors = fieldErrors)

private val logger = Logger.withTag("UpdateUser")
