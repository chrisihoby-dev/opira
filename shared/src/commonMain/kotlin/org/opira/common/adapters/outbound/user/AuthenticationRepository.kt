package org.opira.common.adapters.outbound.user

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.exceptions.HttpRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import org.opira.common.types.MailCatcherFinder
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.LoginErrorSource.EMAIL
import org.opira.user.domain.core.LoginErrorSource.GENERIC
import org.opira.user.domain.core.LoginErrorSource.NETWORK_ERROR
import org.opira.user.domain.core.LoginResponse
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.isValidEmail

internal const val TOO_MANY_ATTEMPTS_MESSAGE = "Too many attempts. Wait a minute, then try again."
internal const val SERVER_UNREACHABLE_MESSAGE = "Cannot reach the server. Check your connection and try again."

/** [mailCatcherUrl] is an address on the computer that runs the stack: a phone cannot open it, so the text names that computer. */
private fun unconfirmedMessage(mailCatcherUrl: String?): String = "Your email is not confirmed yet. " +
    if (mailCatcherUrl == null) {
        "Open the link we sent you, then log in."
    } else {
        "This is a local demo: on the computer that runs it, open $mailCatcherUrl to find the link, then log in."
    }

/**
 * Authentication adapter that delegates to Supabase Auth.
 *
 * Exposes login operation. The public return type for login is the domain-level sealed type [LoginResponse].
 */
class AuthenticationRepository(
    private val supabase: SupabaseClient,
    private val mailCatcherFinder: MailCatcherFinder,
) {
    private val logger = Logger.withTag("AuthenticationRepository")

    /**
     * Attempts to sign in using Supabase's email/password provider.
     *
     * On success returns [LoginSuccess], otherwise wraps the error message in [LoginError].
     * A refusal by the auth server gets the same generic message whatever the cause, so the answer never reveals
     * whether an account exists; [LoginError.source] tells the UI which fields to highlight. Two refusals are named, and
     * neither reveals anything: the email is not confirmed yet, which the auth server says only after the right password,
     * and too many attempts, which depends on the caller's address alone.
     * A request that got no answer (connection failure or timeout) says so instead, with [NETWORK_ERROR]: no field
     * is wrong then, and blaming the credentials would send the user looking in the wrong place.
     */
    suspend fun login(email: String, password: String): LoginResponse {
        val genericMessage = "Login credentials are invalid. Check that your mail and password are correct"

        return catch({
            // 1. Syntax Validation
            if (!isValidEmail(email)) {
                return@catch LoginError(
                    messageErrors = listOf("Please provide a valid mail"),
                    source = EMAIL
                )
            }

            // 2. Attempt login immediately (Happy Path - 1 Network Call)
            supabase.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            LoginSuccess("$email logged in successfully")
        }) { exception ->
            // 3. On failure, do not leak user existence: every refusal gets the same message (Security Fix)
            // The cause is logged where it is not the server's answer, without the credentials: the screen shows one
            // message for every network failure, and only the log tells a wrong address from a broken client.
            when (exception) {
                is HttpRequestException, is HttpRequestTimeoutException -> {
                    logger.w(exception) { "Login got no answer from the auth server" }
                    LoginError(messageErrors = listOf(SERVER_UNREACHABLE_MESSAGE), source = NETWORK_ERROR)
                }
                is AuthRestException -> when (exception.errorCode) {
                    AuthErrorCode.EmailNotConfirmed ->
                        LoginError(messageErrors = listOf(unconfirmedMessage(mailCatcherFinder())), source = GENERIC)
                    AuthErrorCode.OverRequestRateLimit ->
                        LoginError(messageErrors = listOf(TOO_MANY_ATTEMPTS_MESSAGE), source = GENERIC)
                    else -> LoginError(messageErrors = listOf(genericMessage), source = LoginErrorSource.BOTH)
                }
                else -> {
                    logger.e(exception) { "Login failed unexpectedly" }
                    LoginError(messageErrors = listOf(genericMessage), source = GENERIC)
                }
            }
        }
    }

    suspend fun ssoLogin(providerType: OAuthProviderType): LoginResponse {
        return catch({
            when (providerType) {
                OAuthProviderType.GOOGLE -> supabase.auth.signInWith(Google)
            }
            LoginSuccess("Redirecting to ${providerType.name} login...")
        }) { _ ->
            LoginError(
                messageErrors = listOf("Failed to initiate ${providerType.name} login"),
                source = GENERIC
            )
        }
    }
}
