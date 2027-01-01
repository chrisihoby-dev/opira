package org.opira.user.application.usecase.auth

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import org.opira.user.application.ports.outbound.auth.AuthAccountsFetcher
import org.opira.user.application.ports.outbound.auth.EmailConflictsSaver
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.application.ports.outbound.auth.StoredUsersFetcher
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.EmailConflict
import org.opira.user.domain.core.ProfilesRepaired
import org.opira.user.domain.core.RepairProfilesError
import org.opira.user.domain.core.RepairProfilesResponse
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.toUpdateCommand

private val logger = Logger.withTag("RepairProfiles")

/** An account changed more recently than this is left alone: its own event, or a profile update, may still be on its way. */
private val SETTLING_TIME = 1.minutes

/** What keeps a stored user from being in step with their account. */
private sealed interface ProfileGap {
    /** A user of a provider such as Google who is not stored, or whose email, confirmation or roles are out of date. */
    data class OutOfDate(val command: SsoUpdateUserCommand) : ProfileGap

    /** A user of an account made by email who confirmed the address, which is not recorded. */
    data class Unconfirmed(val command: ConfirmEmailCommand) : ProfileGap

    data class EmailTaken(val holder: User, val holderHasAccount: Boolean) : ProfileGap
}

/**
 * Compares the accounts of the auth server with the stored users, and repairs what a lost event left behind: the auth server
 * sends each event once, so an event sent while the book API or its database is down never comes back.
 *
 * The accounts are the reference, and what is repaired goes through the same steps as an event ([ssoUpdateUser],
 * [confirmEmail]), so what a user chose here is kept. Nothing is written for a user in step, and running it twice, or on
 * two instances at once, ends in the same state.
 *
 * An account made by email that has no stored user is left alone: some have none on purpose, such as the scraper's.
 */
context(
    fetchAccounts: AuthAccountsFetcher,
    fetchStoredUsers: StoredUsersFetcher,
    syncSsoUser: SsoUserSyncer,
    markEmailVerified: EmailVerificationMarker,
    saveConflicts: EmailConflictsSaver,
)
suspend fun repairProfiles(now: Instant): RepairProfilesResponse =
    catch({
        val gaps = findGaps(fetchAccounts())

        val conflicts = gaps.mapNotNull { (account, gap) ->
            if (gap is ProfileGap.EmailTaken) account.conflictOver(gap, now) else null
        }
        val results = gaps.filter { (account, _) -> account.isSettled(now) }.mapNotNull { (_, gap) -> repair(gap) }

        ProfilesRepaired(
            repaired = results.count { it },
            failed = results.count { !it },
            conflicts = saveConflicts(conflicts),
        ).also { it.log(now) }
    }) { failure ->
        logger.e(failure) { "The profiles could not be compared with the accounts of the auth server" }
        RepairProfilesError("The profiles could not be compared with the accounts. Try again later.")
    }

context(fetchStoredUsers: StoredUsersFetcher)
private suspend fun findGaps(accounts: List<AuthAccount>): List<Pair<AuthAccount, ProfileGap>> {
    val users = fetchStoredUsers(userIds = accounts.map { it.userId }, emails = accounts.map { it.email })
    val usersById = users.associateBy { it.userId }
    // Two users can share an address when one was stored before emails were kept in lower case.
    val usersByEmail = users.groupBy { it.email }
    val accountIds = accounts.mapTo(mutableSetOf()) { it.userId }

    return accounts.mapNotNull { account ->
        (val userId, val email, val fromProvider) = account
        val holder = usersByEmail[email]?.firstOrNull { it.userId != userId }
        val gap = when {
            holder != null && fromProvider -> ProfileGap.EmailTaken(holder, holderHasAccount = holder.userId in accountIds)
            else -> account.gapWith(stored = usersById[userId])
        }
        gap?.let { account to it }
    }
}

private fun AuthAccount.gapWith(stored: User?): ProfileGap? = when {
    !fromProvider -> ProfileGap.Unconfirmed(ConfirmEmailCommand(userId)).takeIf { emailVerified && stored?.emailVerified == false }
    stored == null || !isInStepWith(stored) -> ProfileGap.OutOfDate(toUpdateCommand())
    else -> null
}

/** Only what an event replaces is compared: the names and the picture of a provider only ever fill a gap. */
private fun AuthAccount.isInStepWith(stored: User): Boolean =
    stored.email == email &&
        (stored.emailVerified || !emailVerified) &&
        (roles == null || roles.toSet() == stored.roles.toSet())

private fun AuthAccount.isSettled(now: Instant): Boolean = updatedAt == null || updatedAt <= now - SETTLING_TIME

private fun AuthAccount.conflictOver(taken: ProfileGap.EmailTaken, now: Instant): EmailConflict {
    (val holder, val holderHasAccount) = taken
    (val holderId = userId, val username) = holder
    return EmailConflict(
        userId = userId,
        email = email,
        heldByUserId = holderId.orEmpty(),
        heldByUsername = username,
        holderHasAccount = holderHasAccount,
        since = now,
    )
}

/** Whether the repair was saved, or `null` when no repair can solve the gap. */
context(syncSsoUser: SsoUserSyncer, markEmailVerified: EmailVerificationMarker)
private suspend fun repair(gap: ProfileGap): Boolean? = when (gap) {
    is ProfileGap.OutOfDate -> ssoUpdateUser(gap.command) is UserUpdateSuccess
    is ProfileGap.Unconfirmed -> confirmEmail(gap.command) is UserUpdateSuccess
    is ProfileGap.EmailTaken -> null
}

/** Says what was done, and names a conflict once, when it is first seen: a repair runs every minute. */
private fun ProfilesRepaired.log(now: Instant) {
    if (repaired > 0 || failed > 0) logger.i { "Profiles repaired from the auth server: $repaired; not saved: $failed" }
    conflicts.filter { it.since == now }.forEach { (val userId, val heldByUserId) ->
        logger.w { "User $userId has no profile: user $heldByUserId already has the email of their account" }
    }
}
