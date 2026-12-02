package org.opira.bookapi.application.adapters.inbound.auth.handler

import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.fromValue
import io.ktor.http.auth.HttpAuthHeader.Single
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.auth.service.AuthenticationService
import org.opira.bookapi.application.adapters.inbound.user.service.mappers.toApiBaseResponse
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.routes.AuthRoute.Logout
import org.opira.common.routes.AuthRoute.MailCheck
import org.opira.common.routes.AuthRoute.UserSignup
import org.opira.common.routes.AuthRoute.UsernameCheck
import org.opira.common.utils.KtorTypedRequestHandlerFn
import org.opira.user.application.usecase.search.UserSearchUseCase

private const val MILLISECONDS_PER_SECOND = 1000L

fun handleMailExistenceCheck(userSearchUseCase: UserSearchUseCase): KtorTypedRequestHandlerFn<MailCheck> =
    {
        when (val response = userSearchUseCase.doesEmailExist(it.email).toApiBaseResponse(it.email)) {
            is ApiError -> call.respond(status = fromValue(response.code), message = response)
            else -> call.respond(status = OK, message = response)
        }
    }

fun handleUsernameExistenceCheck(userSearchUseCase: UserSearchUseCase): KtorTypedRequestHandlerFn<UsernameCheck> =
    {
        when (val response = userSearchUseCase.doesUsernameExist(it.username).toApiBaseResponse(it.username)) {
            is ApiError -> call.respond(status = fromValue(response.code), message = response)
            else -> call.respond(status = OK, message = response)
        }
    }

fun handleSignupRequest(authenticationService: AuthenticationService): KtorTypedRequestHandlerFn<UserSignup> =
    {
        when (val response = authenticationService.signUpClient(call.receive<RegistrationPayload>())) {
            is ApiError -> call.respond(status = fromValue(response.code), message = response)
            is ApiFieldError -> call.respond(status = fromValue(response.code), message = response)
            else -> call.respond(status = OK, message = response)
        }
    }

fun handleLogout(authenticationService: AuthenticationService): KtorTypedRequestHandlerFn<Logout> =
    {
        val rawToken = (call.request.parseAuthorizationHeader() as? Single)?.blob
            ?: call.request.queryParameters["token"]
        val principal = call.principal<JWTPrincipal>()
        val userId = principal?.payload?.getClaim("sub")?.asString()
        val exp = principal?.payload?.expiresAt?.time?.div(MILLISECONDS_PER_SECOND) ?: 0L

        when (val response = authenticationService.revokeUserToken(rawToken, userId, exp)) {
            is ApiError -> call.respond(status = fromValue(response.code), message = response)
            else -> call.respond(status = OK, message = response)
        }
    }

