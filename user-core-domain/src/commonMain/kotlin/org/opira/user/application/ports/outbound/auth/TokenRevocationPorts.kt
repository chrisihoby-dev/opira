package org.opira.user.application.ports.outbound.auth

/**
 * Outbound port for persisting a revoked token record.
 */
fun interface TokenRevoker {
    suspend operator fun invoke(
        tokenHash: String,
        userId: String,
        expiresAtEpochSeconds: Long
    )
}

/**
 * Outbound port for checking whether a given token hash is revoked.
 */
fun interface TokenRevocationChecker {
    suspend operator fun invoke(tokenHash: String): Boolean
}

/**
 * Outbound port for hashing a token string in a platform-agnostic manner.
 */
fun interface TokenHasher {
    operator fun invoke(token: String): String
}
