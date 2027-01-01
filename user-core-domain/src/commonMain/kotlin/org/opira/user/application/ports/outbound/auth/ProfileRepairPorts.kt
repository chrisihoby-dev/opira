package org.opira.user.application.ports.outbound.auth

import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.EmailConflict
import org.opira.user.domain.core.User

/** Reads every account the auth server holds that has an email. Throws when it cannot read them all. */
fun interface AuthAccountsFetcher {
    suspend operator fun invoke(): List<AuthAccount>
}

/** Reads the stored users that have one of these ids or one of these emails. */
fun interface StoredUsersFetcher {
    suspend operator fun invoke(userIds: List<String>, emails: List<Email>): List<User>
}

/**
 * Makes [EmailConflict]s the stored ones, and returns them as stored: one that was known already keeps the date it was first
 * seen, and one that is not in the list any more is removed.
 */
fun interface EmailConflictsSaver {
    suspend operator fun invoke(conflicts: List<EmailConflict>): List<EmailConflict>
}

/** Reads the conflicts the last repair left, the oldest first. */
fun interface EmailConflictsFetcher {
    suspend operator fun invoke(): List<EmailConflict>
}
