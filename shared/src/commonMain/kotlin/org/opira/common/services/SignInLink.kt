package org.opira.common.services

import io.github.jan.supabase.auth.AuthConfig
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.serialization.SerializationException
import org.opira.common.adapters.outbound.user.SERVER_UNREACHABLE_MESSAGE
import org.opira.common.adapters.outbound.user.TOO_MANY_ATTEMPTS_MESSAGE

private const val SIGN_IN_LINK_SCHEME = "opira"
private const val SIGN_IN_LINK_HOST = "login-callback"

/**
 * Brings a Google sign-in back to the app through the link `opira://login-callback`.
 *
 * Any app on the phone can register for that link, so what it carries must be useless to another app. With PKCE it carries
 * a code that works once, and only together with a secret kept in this app's storage; with the library's default flow it
 * would carry the session itself. A link made by someone else cannot sign this phone in to their account either.
 */
fun AuthConfig.signInThroughAppLink() {
    scheme = SIGN_IN_LINK_SCHEME
    host = SIGN_IN_LINK_HOST
    flowType = FlowType.PKCE
}

/**
 * What to tell the user when the code of a sign-in link could not be exchanged for a session. `null` when the app holds no
 * secret, for which the library throws an [IllegalArgumentException]: no sign-in is under way, so the link is an old one or
 * one the user did not ask for.
 */
fun signInLinkFailureMessage(error: Throwable): String? = when (error) {
    is HttpRequestException, is HttpRequestTimeoutException -> SERVER_UNREACHABLE_MESSAGE
    is AuthRestException if error.errorCode == AuthErrorCode.OverRequestRateLimit -> TOO_MANY_ATTEMPTS_MESSAGE
    // An answer that cannot be read: also an IllegalArgumentException, but the user is waiting for this sign-in.
    is SerializationException -> SIGN_IN_NOT_FINISHED_MESSAGE
    is IllegalArgumentException -> null
    else -> SIGN_IN_NOT_FINISHED_MESSAGE
}

private const val SIGN_IN_NOT_FINISHED_MESSAGE = "The sign-in with Google did not finish. Try again."
