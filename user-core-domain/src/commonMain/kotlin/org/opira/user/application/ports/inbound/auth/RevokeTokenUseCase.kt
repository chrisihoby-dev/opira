package org.opira.user.application.ports.inbound.auth

import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenResponse

/**
 * Inbound port for revoking an active authentication token.
 */
fun interface RevokeTokenUseCase {
    suspend operator fun invoke(
        command: RevokeTokenCommand
    ): RevokeTokenResponse
}
