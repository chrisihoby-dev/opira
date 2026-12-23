package org.opira.common.ktor

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm.HMAC256
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.auth.HttpAuthHeader.Single
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.response.respond
import org.opira.common.adapters.outbound.user.dtos.ApiError

/**
 * Configures JWT-based authentication for the server.
 *
 * Registers the `auth-jwt` auth provider that validates access tokens issued by Supabase
 * using the configured HMAC secret, audience, and issuer. On authentication failure,
 * replies with 401 Unauthorized and a structured [ApiError].
 *
 * Required configuration keys:
 * - `supabase.domain` (a bare host for a hosted project, or a URL with its scheme for a self-hosted stack, see [supabaseIssuer])
 * - `supabase.auth.signingSecret` (no default: the app does not start without it, see [requiredSecret])
 * - `supabase.auth.standardApiAudience`
 */

private const val JWT_CLOCK_LEEWAY_SECONDS = 60L
private const val AUTH_PATH = "/auth/v1"

/** Carries the session token of a WebSocket handshake, the one request a browser cannot add a header to. */
internal const val WEBSOCKET_TOKEN_PARAMETER = "token"

/**
 * The `iss` claim the auth server puts in its access tokens, derived from the configured `supabase.domain`.
 *
 * A bare host (`abc.supabase.co`) is a hosted project, reached over HTTPS. A value that already has a scheme
 * (`http://gateway:8000`, a self-hosted stack inside Docker) is used as is, so plain HTTP works. The auth server must be
 * configured with the same issuer (`GOTRUE_JWT_ISSUER`): it is only compared as text, never requested.
 */
fun supabaseIssuer(domain: String): String {
    val base = domain.trim().trimEnd('/')
    val hasScheme = base.startsWith("http://") || base.startsWith("https://")
    return (if (hasScheme) base else "https://$base") + AUTH_PATH
}

fun Application.configureAuth(
    isTokenRevoked: (suspend (String) -> Boolean)? = null
) {
    val domain = environment.config.property("supabase.domain").getString()
    val signingSecret = environment.config.requiredSecret("supabase.auth.signingSecret", "SUPABASE_SIGNING_SECRET")
    val m2mAudience = environment.config.property("supabase.auth.standardApiAudience").getString()
    install(Authentication) {
        jwt("auth-jwt") {
            realm = "opira-api"
            val authDomain = supabaseIssuer(domain)
            verifier(
                JWT.require(HMAC256(signingSecret)) // Use Auth0-provided secret
                    .withAudience(m2mAudience)
                    .withIssuer(authDomain)
                    .acceptLeeway(JWT_CLOCK_LEEWAY_SECONDS)
                    .build()
            )
            authHeader { call ->
                val isWebSocket = call.request.headers["Upgrade"]?.equals("websocket", ignoreCase = true) == true
                if (isWebSocket) {
                    call.request.queryParameters[WEBSOCKET_TOKEN_PARAMETER]
                        ?.let { Single("Bearer", it) }
                        ?: call.request.parseAuthorizationHeader()
                } else {
                    call.request.parseAuthorizationHeader()
                }
            }
            validate { credential ->
                val userId = credential.payload.getClaim("sub").asString()
                if (userId != null) {
                    val isWebSocket = request.headers["Upgrade"]?.equals("websocket", ignoreCase = true) == true
                    val rawToken = (request.parseAuthorizationHeader() as? Single)?.blob
                        ?: if (isWebSocket) request.queryParameters[WEBSOCKET_TOKEN_PARAMETER] else null
                    if (rawToken != null && isTokenRevoked?.invoke(rawToken) == true) {
                        null
                    } else {
                        JWTPrincipal(credential.payload)
                    }
                } else {
                    null
                }
            }
            challenge { _, _ ->
                call.respond(
                    Unauthorized,
                    ApiError(Unauthorized.value, listOf("Token is not valid or has expired"))
                )
            }
        }
    }
}

