package org.opira.scrapapi.scraper.application.ports.outbound.auth

/**
 * Whether the auth server has stopped accepting [rawToken]: `true` when it refuses the token (its session was logged
 * out, its user was deleted or banned), `false` when the session is still live, and `null` when it cannot tell (the
 * auth server is unreachable or failing). The caller decides what an unknown answer means.
 */
fun interface RawTokenRevocationChecker {
    suspend operator fun invoke(rawToken: String): Boolean?
}
