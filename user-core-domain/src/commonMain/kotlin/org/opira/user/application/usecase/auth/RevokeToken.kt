package org.opira.user.application.usecase.auth

import arrow.core.raise.ensure
import arrow.core.raise.fold
import org.opira.user.application.ports.outbound.auth.TokenHasher
import org.opira.user.application.ports.outbound.auth.TokenRevoker
import org.opira.user.domain.core.RevokeTokenCommand
import org.opira.user.domain.core.RevokeTokenError
import org.opira.user.domain.core.RevokeTokenResponse
import org.opira.user.domain.core.RevokeTokenSuccess

private const val MIN_EXPIRATION_TIMESTAMP = 1L

/**
 * Validates and revokes an active authentication token.
 */
context(
    tokenRevoker: TokenRevoker,
    tokenHasher: TokenHasher
)
suspend fun revokeToken(
    command: RevokeTokenCommand
): RevokeTokenResponse =
    fold(
        block = {
            ensure(command.token.isNotBlank()) {
                RevokeTokenError(listOf("Token cannot be blank"))
            }
            ensure(command.userId.isNotBlank()) {
                RevokeTokenError(listOf("User ID cannot be blank"))
            }
            ensure(command.expiresAtEpochSeconds >= MIN_EXPIRATION_TIMESTAMP) {
                RevokeTokenError(listOf("Invalid expiration timestamp"))
            }

            val tokenHash = tokenHasher(command.token)
            tokenRevoker(
                tokenHash = tokenHash,
                userId = command.userId,
                expiresAtEpochSeconds = command.expiresAtEpochSeconds
            )

            RevokeTokenSuccess()
        },
        recover = { it },
        transform = { it }
    )
