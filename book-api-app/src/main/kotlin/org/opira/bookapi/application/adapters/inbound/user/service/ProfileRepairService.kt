package org.opira.bookapi.application.adapters.inbound.user.service

import org.opira.common.adapters.outbound.user.dtos.EmailConflictDto
import org.opira.common.adapters.outbound.user.dtos.ProfileRepairResponse
import org.opira.user.application.ports.inbound.auth.RepairProfilesUseCase
import org.opira.user.application.ports.outbound.auth.EmailConflictsFetcher
import org.opira.user.domain.core.EmailConflict
import org.opira.user.domain.core.ProfilesRepaired
import org.opira.user.domain.core.RepairProfilesResponse

/** Lets an admin start the repair that also runs every minute, and see what it cannot repair. */
class ProfileRepairService(
    private val repairProfiles: RepairProfilesUseCase,
    private val fetchConflicts: EmailConflictsFetcher,
) {
    /** Repairs the profiles now, without waiting for the next minute. */
    suspend fun repairNow(): RepairProfilesResponse = repairProfiles()

    /** The conflicts the last repair left. */
    suspend fun conflicts(): List<EmailConflictDto> = fetchConflicts().map { it.toDto() }
}

fun ProfilesRepaired.toDto() = ProfileRepairResponse(
    repaired = repaired,
    failed = failed,
    conflicts = conflicts.map { it.toDto() },
)

private fun EmailConflict.toDto() = EmailConflictDto(
    userId = userId,
    email = email.value,
    heldByUserId = heldByUserId,
    heldByUsername = heldByUsername,
    holderHasAccount = holderHasAccount,
    since = since.toString(),
)
