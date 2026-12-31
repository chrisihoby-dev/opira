package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.RepairProfilesResponse

/** Brings the stored users back in step with the accounts of the auth server. */
fun interface RepairProfilesUseCase {
    suspend operator fun invoke(): RepairProfilesResponse
}
