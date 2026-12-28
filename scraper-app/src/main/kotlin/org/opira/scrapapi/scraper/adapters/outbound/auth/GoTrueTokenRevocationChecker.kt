package org.opira.scrapapi.scraper.adapters.outbound.auth

import arrow.core.raise.catch
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.ktor.http.HttpStatusCode
import org.opira.scrapapi.scraper.application.ports.outbound.auth.RawTokenRevocationChecker
import org.slf4j.Logger
import org.slf4j.LoggerFactory

private val logger: Logger = LoggerFactory.getLogger(GoTrueTokenRevocationChecker::class.java)

/**
 * Asks GoTrue about a token with `GET /user`, sent with that token. GoTrue looks up the session the token names and
 * answers 4xx when it is gone (`session_not_found` after a logout), when the user was deleted or banned, or when the
 * token is malformed: the token is then revoked. Any other failure (no connection, 5xx, 429) means it cannot tell.
 *
 * [supabase] must be a client of its own, never the one logged in as the scraper's service user: on a
 * `session_not_found` answer supabase-kt clears the session of the client that made the call.
 */
class GoTrueTokenRevocationChecker(private val supabase: SupabaseClient) : RawTokenRevocationChecker {
    override suspend fun invoke(rawToken: String): Boolean? = catch({
        supabase.auth.retrieveUser(rawToken)
        false
    }) { failure ->
        if (failure is RestException && failure.statusCode.isRefusal()) {
            true
        } else {
            logger.warn("Could not ask the auth server whether a token is still valid: ${failure::class.simpleName}")
            null
        }
    }
}

/** A 4xx answer is GoTrue refusing the token; 429 only says it is too busy to look. */
private fun Int.isRefusal(): Boolean =
    this in HttpStatusCode.BadRequest.value until HttpStatusCode.InternalServerError.value &&
        this != HttpStatusCode.TooManyRequests.value
