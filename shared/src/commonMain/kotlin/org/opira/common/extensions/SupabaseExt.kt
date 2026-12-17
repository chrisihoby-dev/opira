package org.opira.common.extensions

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.ktor.client.plugins.auth.providers.BearerTokens

private val kLogger = Logger.withTag("SupabaseExt")

/**
 * Retrieves the current Supabase auth session, if any, and converts it to Ktor [BearerTokens].
 *
 * This is useful for configuring authenticated [io.ktor.client.HttpClient] instances with
 * a bearer token provider in multiplatform code.
 *
 * @return [BearerTokens] containing the access and refresh tokens, or `null` if no session exists.
 */
fun SupabaseClient.getCurrentBearerToken(): BearerTokens? =
    this.auth.currentSessionOrNull()?.let {
        BearerTokens(accessToken = it.accessToken, refreshToken = it.refreshToken)
    }

/**
 * Attempts to login with the provided credentials and returns [BearerTokens] on success.
 * If a valid session already exists, it returns tokens from that session without re-authenticating,
 * unless [forceRefresh] is set to true.
 *
 * @param mail the email to login with
 * @param pass the password to login with
 * @param forceRefresh if true, performs a sign-in even if a session already exists
 * @return [BearerTokens] if login is successful or session exists, or `null` if it fails.
 */
suspend fun SupabaseClient.loginAndGetBearerToken(
    mail: String,
    pass: String,
    forceRefresh: Boolean = false
): BearerTokens? {
    if (!forceRefresh) {
        val currentSession = this.auth.currentSessionOrNull()
        if (currentSession != null) {
            return BearerTokens(accessToken = currentSession.accessToken, refreshToken = currentSession.refreshToken)
        }
    }

    return catch({
        this.auth.signInWith(Email) {
            email = mail
            password = pass
        }
        getCurrentBearerToken()
    }) {
        kLogger.w { "Supabase login failed for $mail" }
        null
    }
}
