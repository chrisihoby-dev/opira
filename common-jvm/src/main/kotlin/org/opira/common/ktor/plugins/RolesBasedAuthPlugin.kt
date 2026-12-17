package org.opira.common.ktor.plugins

import arrow.core.raise.catch
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.auth.AuthenticationChecked
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.utils.jsonConfig

class RoleBasedAuthConfig {
    var roles: Set<String> = emptySet()
}

@Serializable
data class AppMetaData(
    @SerialName("provider")
    val provider: String? = null,
    @SerialName("providers")
    val providers: List<String?>? = null,
    @SerialName("roles")
    val roles: List<String?>? = null,
)

val RoleBasedAuthorization = createRouteScopedPlugin(
    name = "RoleBasedAuthorization",
    createConfiguration = ::RoleBasedAuthConfig
) {
    val requiredRoles = pluginConfig.roles

    on(AuthenticationChecked) { call ->
        // An earlier plugin may already have answered (CORS refuses an origin that is not allowed): answering again
        // would only throw "response was already completed".
        if (call.response.isCommitted) return@on
        /**
         * pointing out 'auth-jwt' is relevant in here, otherwise principal would be null
         */
        val principal = call.principal<JWTPrincipal>("auth-jwt") ?: run {
            call.respond(
                Unauthorized,
                ApiError(Unauthorized.value, listOf("Authentication required"))
            )
            return@on
        }

        val userRoles = principal.getUserRoles()

        if (requiredRoles.isNotEmpty() && userRoles.none { it in requiredRoles }) {
            call.respond(
                Forbidden,
                ApiError(
                    Forbidden.value,
                    listOf(
                        """Insufficient permissions: ${requiredRoles.joinToString(", ")} 
                        |role(s) ${if (requiredRoles.size == 1) "is" else "are"} required to use this route
""".trimMargin()
                    )
                )
            )
        }
    }
}

class RoleRouteSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent

    override fun toString(): String = ""
}

fun Route.withRoles(vararg roles: String, build: Route.() -> Unit) {
    val authorizedRoute = createChild(RoleRouteSelector())
    authorizedRoute.install(RoleBasedAuthorization) {
        this.roles = roles.toSet()
    }
    authorizedRoute.build()
}

private const val ADMIN_ROLE = "admin"

/**
 * Resolves user roles from either direct JWT claims or Supabase `app_metadata`.
 */
fun JWTPrincipal.getUserRoles(): List<String> {
    val directRoles = catch({ payload.getClaim("roles")?.asList(String::class.java) }) { null }
    if (!directRoles.isNullOrEmpty()) return directRoles

    val appMetaDataClaim = payload.getClaim("app_metadata")
    if (appMetaDataClaim == null || appMetaDataClaim.isNull) return emptyList()
    val appMetaDataString = appMetaDataClaim.toString()
    val appMetadata = catch({ jsonConfig.decodeFromString<AppMetaData>(appMetaDataString) }) { null }
    return appMetadata?.roles?.filterNotNull().orEmpty()
}

/**
 * Checks whether the authenticated principal has the given role.
 */
fun JWTPrincipal.hasRole(role: String): Boolean = getUserRoles().contains(role)

/**
 * Checks whether the authenticated principal has the administrator role.
 */
fun JWTPrincipal.isAdmin(): Boolean = hasRole(ADMIN_ROLE)

