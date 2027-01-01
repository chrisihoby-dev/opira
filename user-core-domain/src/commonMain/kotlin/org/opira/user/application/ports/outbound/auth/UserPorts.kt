package org.opira.user.application.ports.outbound.auth

import org.opira.user.domain.core.Email
import org.opira.user.domain.core.LoginResponse
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserEntity

fun interface UserByIdFinder {
    suspend operator fun invoke(id: String): User?
}

fun interface UserByEmailFinder {
    suspend operator fun invoke(email: Email): User?
}

fun interface UserByUsernameFinder {
    suspend operator fun invoke(username: String): User?
}

fun interface SignupHandler {
    suspend operator fun invoke(
        email: Email,
        username: String,
        password: String,
        roles: List<String>
    ): SignupBaseResponse
}

fun interface LoginHandler {
    suspend operator fun invoke(email: String, password: String): LoginResponse
}


/** Whether the auth server holds an account with this id; `null` when it cannot tell (unreachable, refused). */
fun interface AuthAccountChecker {
    suspend operator fun invoke(userId: String): Boolean?
}

fun interface UserSaver {
    suspend operator fun invoke(user: UserEntity): RegistrationResponse
}

/**
 * Pushes an updated profile to the auth server. It has the same shape as [UserSaver] but is a type of its own,
 * so the compiler refuses the store where the auth push is expected, and the other way round.
 */
fun interface UserAuthSyncer {
    suspend operator fun invoke(user: UserEntity): RegistrationResponse
}

/**
 * Stores what one auth-server event says about an SSO user ([SsoUserSync]) in one step that another event cannot
 * interleave with, creating the user if it is not stored yet, and returns the user as stored. A name or a picture the
 * user already has is never replaced by the provider's. A new user gets [SsoUserSync.usernameIfNew], or
 * [SsoUserSync.usernameIfTaken] when that one is another user's, so a username never prevents a user from being stored.
 * Throws when the store refuses it for another reason, for example when the email belongs to another user.
 */
fun interface SsoUserSyncer {
    suspend operator fun invoke(sync: SsoUserSync): UserEntity
}

/** Marks the email of a stored user as verified and returns the user, or `null` when no such user is stored. */
fun interface EmailVerificationMarker {
    suspend operator fun invoke(userId: String): UserEntity?
}

fun interface SignupCanceler {
    suspend operator fun invoke(id: String)
}

interface UserUniquenessPorts {
    val emailChecker: EmailUniquenessChecker
    val usernameChecker: UsernameUniquenessChecker
}

interface AuthRegistrationPorts {
    val handler: SignupHandler
    val canceler: SignupCanceler
}

fun interface SsoHandler {
    suspend operator fun invoke(provider: OAuthProviderType): LoginResponse
}
