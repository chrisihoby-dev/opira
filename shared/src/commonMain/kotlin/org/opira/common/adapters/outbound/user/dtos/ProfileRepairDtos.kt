package org.opira.common.adapters.outbound.user.dtos

import kotlinx.serialization.Serializable

/** What a repair of the profiles did: [failed] ones are tried again at the next repair, [conflicts] need a person. */
@Serializable
data class ProfileRepairResponse(
    val repaired: Int,
    val failed: Int,
    val conflicts: List<EmailConflictDto>,
)

/**
 * A user who signs in but has no profile, because the profile of another user, [heldByUserId], has the email of their
 * account. [holderHasAccount] is `false` when nobody can sign in to that other profile any more.
 */
@Serializable
data class EmailConflictDto(
    val userId: String,
    val email: String,
    val heldByUserId: String,
    val heldByUsername: String? = null,
    val holderHasAccount: Boolean,
    val since: String,
)
