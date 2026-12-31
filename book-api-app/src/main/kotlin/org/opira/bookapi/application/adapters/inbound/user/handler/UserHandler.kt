package org.opira.bookapi.application.adapters.inbound.user.handler

import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.HttpStatusCode.Companion.fromValue
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.user.service.ProfileRepairService
import org.opira.bookapi.application.adapters.inbound.user.service.UserService
import org.opira.bookapi.application.adapters.inbound.user.service.toDto
import org.opira.common.adapters.outbound.user.dtos.AdminUpdateUserPayload
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiFieldError
import org.opira.common.adapters.outbound.user.dtos.UpdateProfilePayload
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchErrorDto
import org.opira.common.adapters.outbound.user.dtos.toSafePublicProfile
import org.opira.common.ktor.plugins.isAdmin
import org.opira.common.routes.AdminRoute
import org.opira.common.routes.UserRoute.GetUserByEmail
import org.opira.common.routes.UserRoute.GetUserById
import org.opira.common.routes.UserRoute.GetUserByUsername
import org.opira.common.routes.UserRoute.SearchUsers
import org.opira.common.routes.UserRoute.UpdateUser
import org.opira.common.utils.KtorTypedRequestHandlerFn
import org.opira.user.domain.core.ProfilesRepaired
import org.opira.user.domain.core.RepairProfilesError

private const val HEADER_LOAD_TEST = "X-Load-Test"
private const val HEADER_LOAD_TEST_VALUE = "true"

fun handleSearchUsers(userService: UserService): KtorTypedRequestHandlerFn<SearchUsers> = {
    when (val response = userService.searchUsers(it.term, it.page, it.size)) {
        is UserSearchErrorDto -> call.respond(status = InternalServerError, message = response)
        else -> call.respond(status = OK, message = response)
    }
}

fun handleRepairProfiles(profileRepairService: ProfileRepairService): KtorTypedRequestHandlerFn<AdminRoute.RepairProfiles> = {
    when (val response = profileRepairService.repairNow()) {
        is ProfilesRepaired -> call.respond(OK, response.toDto())
        is RepairProfilesError ->
            call.respond(ServiceUnavailable, ApiError(ServiceUnavailable.value, listOf(response.message)))
    }
}

fun handleEmailConflicts(profileRepairService: ProfileRepairService): KtorTypedRequestHandlerFn<AdminRoute.EmailConflicts> = {
    call.respond(OK, profileRepairService.conflicts())
}

fun handleUserById(userService: UserService): KtorTypedRequestHandlerFn<GetUserById> = { resource ->
    val principal = call.principal<JWTPrincipal>()
    val callingUserId = principal?.payload?.getClaim("sub")?.asString()

    if (callingUserId.isNullOrBlank()) {
        call.respond(Unauthorized, ApiError(Unauthorized.value, listOf("Authentication required")))
    } else {
        val isAdmin = principal.isAdmin()
        if (callingUserId != resource.userId && !isAdmin) {
            call.respond(
                Forbidden,
                ApiError(Forbidden.value, listOf("Forbidden: you cannot access another user's profile"))
            )
        } else {
            when (val response = userService.getClientByUserId(resource.userId)) {
                is ApiError -> call.respond(status = fromValue(response.code), message = response)
                else -> call.respond(status = OK, message = response)
            }
        }
    }
}

fun handleUserByUsername(userService: UserService): KtorTypedRequestHandlerFn<GetUserByUsername> = { resource ->
    val principal = call.principal<JWTPrincipal>()
    val callingUserId = principal?.payload?.getClaim("sub")?.asString()

    when (val response = userService.getClientByUsername(resource.username)) {
        is ApiError -> call.respond(status = fromValue(response.code), message = response)
        is UserDto -> {
            val isSelf = callingUserId != null && response.userId == callingUserId
            val isAdmin = principal?.isAdmin() == true
            val sanitized = if (isSelf || isAdmin) response else response.toSafePublicProfile()
            call.respond(status = OK, message = sanitized)
        }
        else -> call.respond(status = OK, message = response)
    }
}

fun handleUserByEmail(userService: UserService): KtorTypedRequestHandlerFn<GetUserByEmail> = { resource ->
    val principal = call.principal<JWTPrincipal>()
    val callingUserId = principal?.payload?.getClaim("sub")?.asString()

    when (val response = userService.getClientByEmail(resource.email)) {
        is ApiError -> call.respond(status = fromValue(response.code), message = response)
        is UserDto -> {
            val isSelf = callingUserId != null && response.userId == callingUserId
            val isAdmin = principal?.isAdmin() == true
            val sanitized = if (isSelf || isAdmin) response else response.toSafePublicProfile()
            call.respond(status = OK, message = sanitized)
        }
        else -> call.respond(status = OK, message = response)
    }
}

fun handleUpdateUser(userService: UserService): KtorTypedRequestHandlerFn<UpdateUser> = {
    val principal = call.principal<JWTPrincipal>()

    principal?.payload?.getClaim("sub")?.asString()?.let { userId ->
        val payload = call.receive<UpdateProfilePayload>()
        when (val response = userService.updateClientProfile(userId, payload)) {
            is ApiError -> call.respond(status = fromValue(response.code), message = response)
            is ApiFieldError -> call.respond(status = fromValue(response.code), message = response)
            else -> call.respond(status = OK, message = response)
        }
    } ?: call.respond(
        status = Unauthorized,
        message = ApiError(Unauthorized.value, listOf("Missing or invalid user ID in token"))
    )
}

fun handleAdminUpdateUser(userService: UserService): KtorTypedRequestHandlerFn<AdminRoute.UpdateUser> = {
    val userId = it.userId
    val isLoadTest = call.request.headers[HEADER_LOAD_TEST].equals(HEADER_LOAD_TEST_VALUE, ignoreCase = true)

    val payload = call.receive<AdminUpdateUserPayload>()
    when (val response = userService.updateClientByAdmin(userId, payload, isLoadTest)) {
        is ApiError -> call.respond(status = fromValue(response.code), message = response)
        is ApiFieldError -> call.respond(status = fromValue(response.code), message = response)
        else -> call.respond(status = OK, message = response)
    }
}
