package org.opira.common.types

import io.ktor.client.plugins.auth.providers.BearerTokens

/**
 * Suspended provider function that returns current [BearerTokens] or `null` when
 * the user is not authenticated. Used to lazily inject tokens into authenticated
 * HTTP clients across platforms.
 */
fun interface BearerTokenBuilder {
    suspend operator fun invoke(): BearerTokens?
}
