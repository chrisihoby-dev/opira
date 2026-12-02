package org.opira.common.adapters.outbound.user

import arrow.core.raise.catch
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.Apple
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.LoginErrorSource.EMAIL
import org.opira.user.domain.core.LoginErrorSource.GENERIC
import org.opira.user.domain.core.LoginResponse
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.isValidEmail

/**
 * Authentication adapter that delegates to Supabase Auth.
 *
 * Exposes login operation. The public return type for login is the domain-level sealed type [LoginResponse].
 */
class AuthenticationRepository(
    private val supabase: SupabaseClient,
) {
    /**
     * Attempts to sign in using Supabase's email/password provider.
     *
     * On success returns [LoginSuccess], otherwise wraps the error message in [LoginError].
     * The error message is generic for security reasons, but [LoginError.source] indicates
     * which field should be highlighted in the UI.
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
            // 3. On failure, do not leak user existence (Security Fix)
            val source = if (exception is AuthRestException) {
                LoginErrorSource.BOTH
            } else {
                GENERIC
            }

            LoginError(
                messageErrors = listOf(genericMessage),
                source = source
            )
        }
    }

    suspend fun ssoLogin(providerType: OAuthProviderType): LoginResponse {
        return catch({
            when (providerType) {
                OAuthProviderType.GOOGLE -> supabase.auth.signInWith(Google)
                OAuthProviderType.APPLE -> supabase.auth.signInWith(Apple)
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
