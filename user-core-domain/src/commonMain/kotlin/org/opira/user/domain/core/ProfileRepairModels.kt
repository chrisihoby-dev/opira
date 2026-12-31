package org.opira.user.domain.core

import kotlin.time.Instant

/** An account as the auth server holds it: what the book API's copy of its user is made from. */
data class AuthAccount(
    val userId: String,
    val email: String,
    /** Whether the user signs in through a provider such as Google, and not only with a password. */
    val fromProvider: Boolean,
    /** Whether the email is known to be the user's. */
    val emailVerified: Boolean,
    val firstName: String? = null,
    val lastName: String? = null,
    val picture: String? = null,
    /** The roles the auth server puts in the user's tokens, or `null` when it has none for them. */
    val roles: List<String>? = null,
    val updatedAt: Instant? = null,
)

/** What an update of the account changes in the stored user, whether an event brought it or a repair found it. */
fun AuthAccount.toUpdateCommand() = SsoUpdateUserCommand(
    userId = userId,
    email = email,
    firstName = firstName,
    lastName = lastName,
    picture = picture,
    roles = roles,
    emailVerified = emailVerified,
)

/**
 * A user who cannot be stored because the email of their account is on the profile of another user, [heldByUserId]. Only a
 * person can say which of the two should keep it. [holderHasAccount] is `false` when the account of that other user is gone:
 * nobody can sign in to their profile any more. [since] is when this was first seen.
 */
data class EmailConflict(
    val userId: String,
    val email: String,
    val heldByUserId: String,
    val heldByUsername: String?,
    val holderHasAccount: Boolean,
    val since: Instant,
)

sealed interface RepairProfilesResponse

/**
 * The profiles were compared with the accounts. [failed] counts those that could not be saved this time and are tried again
 * at the next repair; [conflicts] are those no repair can solve.
 */
data class ProfilesRepaired(
    val repaired: Int,
    val failed: Int,
    val conflicts: List<EmailConflict>,
) : RepairProfilesResponse

/** The comparison could not be made, for example because the auth server or the database did not answer. */
data class RepairProfilesError(val message: String) : RepairProfilesResponse
