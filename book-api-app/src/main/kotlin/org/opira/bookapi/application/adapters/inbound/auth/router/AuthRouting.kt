package org.opira.bookapi.application.adapters.inbound.auth.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.get
import io.github.smiley4.ktoropenapi.resources.post
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.auth.handler.handleLogout
import org.opira.bookapi.application.adapters.inbound.auth.handler.handleMailExistenceCheck
import org.opira.bookapi.application.adapters.inbound.auth.handler.handleSignupRequest
import org.opira.bookapi.application.adapters.inbound.auth.handler.handleUsernameExistenceCheck
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.logoutDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.mailCheckDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.registrationDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.usernameCheckDoc
import org.opira.common.routes.AuthRoute.Logout
import org.opira.common.routes.AuthRoute.MailCheck
import org.opira.common.routes.AuthRoute.UserSignup
import org.opira.common.routes.AuthRoute.UsernameCheck
import org.opira.user.application.usecase.search.UserSearchUseCase

private const val AUTH_JWT_PROVIDER = "auth-jwt"

/**
 * Registers authentication-related endpoints backed by [AuthenticationService] and [UserSearchUseCase].
 * Needs [configureAccountRequestLimit].
 */
fun Route.authRouting(
    userSearchUseCase: UserSearchUseCase,
    authenticationService: AuthenticationService
) {
    limitedPerAddress {
        get<MailCheck>(RouteConfig::mailCheckDoc, handleMailExistenceCheck(userSearchUseCase))
        get<UsernameCheck>(RouteConfig::usernameCheckDoc, handleUsernameExistenceCheck(userSearchUseCase))
        post<UserSignup>(RouteConfig::registrationDoc, handleSignupRequest(authenticationService))
    }
    // Not limited: a refusal would leave the token valid.
    authenticate(AUTH_JWT_PROVIDER) {
        post<Logout>(RouteConfig::logoutDoc, handleLogout(authenticationService))
    }
}

