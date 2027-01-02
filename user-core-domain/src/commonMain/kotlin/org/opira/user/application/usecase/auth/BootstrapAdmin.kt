package org.opira.user.application.usecase.auth

import arrow.core.raise.catch
import org.opira.user.application.ports.outbound.auth.AuthAccountChecker
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.UserByEmailFinder
import org.opira.user.application.ports.outbound.auth.UserByUsernameFinder
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.domain.core.ADMIN_ROLE
import org.opira.user.domain.core.BootstrapAdminAlreadyExists
import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminCreated
import org.opira.user.domain.core.BootstrapAdminCreatedWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminError
import org.opira.user.domain.core.BootstrapAdminExistsWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminRefused
import org.opira.user.domain.core.BootstrapAdminResponse
import org.opira.user.domain.core.BootstrapAdminSkipped
import org.opira.user.domain.core.DEFAULT_USER_ROLE
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserSaved

private const val LOCAL_ADMIN_ID_PREFIX = "admin-local-"

/**
 * Pure domain use case that creates the first administrator, so that somebody can log in to a new installation.
 *
 * Enforces business invariants:
 * - Skips bootstrapping if email or password are blank.
 * - Idempotently returns [BootstrapAdminAlreadyExists] if user exists with [ADMIN_ROLE], or
 *   [BootstrapAdminExistsWithoutAuthAccount] when the auth server has no account with its id (nobody can log in).
 * - Never promotes an account that exists: one that has the email or the username but is not an admin may be anyone's, so
 *   the answer is [BootstrapAdminRefused] and nothing is written.
 * - Attempts external authentication registration. If it is refused or unreachable the admin is still stored under a
 *   deterministic local ID, but the answer is [BootstrapAdminCreatedWithoutAuthAccount] (the admin has no auth account).
 * - Persists the new administrator entity via [UserSaver] and returns [BootstrapAdminCreated].
 */
context(
    findUserByEmail: UserByEmailFinder,
    findUserByUsername: UserByUsernameFinder,
    saveUser: UserSaver,
    signUpAuth: SignupHandler,
    authAccountExists: AuthAccountChecker
)
suspend fun bootstrapAdmin(
    command: BootstrapAdminCommand
): BootstrapAdminResponse {
    val email = Email.of(command.email)
    val password = command.password.trim()
    val username = command.username.trim()

    if (email == null || password.isBlank()) {
        return BootstrapAdminSkipped
    }

    val existingUser = findUserByEmail(email) ?: findUserByUsername(username)
    if (existingUser != null) {
        return if (ADMIN_ROLE in existingUser.roles) {
            answerForExistingAdmin(existingUser, configuredEmail = email)
        } else {
            BootstrapAdminRefused(email = email, username = username)
        }
    }

    val roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
    val account = registerAuthAccount(email, username, password, roles)
    val newAdmin = UserEntity(username = username, email = email, userId = account.userId, roles = roles)

    return when (val saveResult = saveUser(newAdmin)) {
        is RegistrationError -> BootstrapAdminError(
            saveResult.messageErrors.firstOrNull() ?: "Failed to save admin user"
        )
        UserSaved -> account.toResponse(email = email, username = username)
    }
}

/**
 * An existing admin is kept as it is, with a warning when it has no auth account. The answer names the email it is stored
 * under, which is not [configuredEmail] when it was found by its username.
 */
context(authAccountExists: AuthAccountChecker)
private suspend fun answerForExistingAdmin(admin: User, configuredEmail: Email): BootstrapAdminResponse {
    val email = admin.email ?: configuredEmail
    return if (hasAuthAccount(admin.userId) == false) {
        BootstrapAdminExistsWithoutAuthAccount(email = email, userId = admin.userId)
    } else {
        BootstrapAdminAlreadyExists(email = email)
    }
}

/**
 * Whether the user's auth account exists (`null` when the auth server cannot tell). An id this use case made up locally
 * never had an account, so only other ids are checked with the auth server.
 */
context(authAccountExists: AuthAccountChecker)
private suspend fun hasAuthAccount(userId: String?): Boolean? =
    if (userId == null || userId.startsWith(LOCAL_ADMIN_ID_PREFIX)) false else authAccountExists(userId)

/** The id the admin is stored under, and why the auth server did not create an account for it (`null` when it did). */
private data class AdminAuthAccount(val userId: String, val authFailure: String?) {
    fun toResponse(email: Email, username: String): BootstrapAdminResponse =
        if (authFailure == null) {
            BootstrapAdminCreated(userId = userId, email = email, username = username)
        } else {
            BootstrapAdminCreatedWithoutAuthAccount(userId = userId, email = email, username = username, reason = authFailure)
        }
}

/**
 * Asks the auth server to create the admin's account. The admin is stored either way: without an account it only has a
 * made-up local id, and nobody can log in as it, which the caller must be told.
 */
context(signUpAuth: SignupHandler)
private suspend fun registerAuthAccount(
    email: Email,
    username: String,
    password: String,
    roles: List<String>
): AdminAuthAccount {
    val signupResult = catch({
        signUpAuth(email, username, password, roles)
    }) { SignupError(listOf(it.message ?: "The auth server could not be reached")) }

    return when (signupResult) {
        is SignupSuccess -> AdminAuthAccount(userId = signupResult.userId, authFailure = null)
        is SignupError -> AdminAuthAccount(
            userId = "$LOCAL_ADMIN_ID_PREFIX$username",
            authFailure = signupResult.messageErrors.joinToString("; ").ifBlank { "The auth server refused the signup" }
        )
    }
}
