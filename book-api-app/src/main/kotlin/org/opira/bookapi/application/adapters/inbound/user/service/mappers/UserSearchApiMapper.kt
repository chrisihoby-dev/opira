package org.opira.bookapi.application.adapters.inbound.user.service.mappers

import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.NotFound
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.ApiSingleResponse
import org.opira.common.adapters.outbound.user.dtos.ApiSuccess
import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.user.domain.core.EmailFound
import org.opira.user.domain.core.EmailNotFound
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.SearchResponse
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UsernameFound
import org.opira.user.domain.core.UsernameNotFound


/**
 * Maps a domain search [SearchResponse] to a transport-layer [ApiSingleResponse].
 *
 * Mapping rules:
 * - [User] → [UserDto] with core fields mirrored
 * - Not found variants → [ApiError] with 404 status and a descriptive message
 * - Found variants (existence checks) → [ApiSuccess] with a brief message
 * - [SearchInfraError] → [ApiError] with 500 status and backend cause
 *
 * @param parameter the user-supplied identifier (id, email, username) echoed in messages
 */
fun SearchResponse.toApiBaseResponse(parameter: String): ApiSingleResponse = when (this) {
    is User -> UserDto(
        createdAt = this.createdAt.toString(),
        firstName = this.firstName,
        name = this.name,
        email = this.email?.value,
        emailVerified = this.emailVerified,
        updatedAt = this.updatedAt.toString(),
        userId = this.userId,
        username = this.username,
        phoneNumber = this.phoneNumber,
        address = this.address,
        picture = this.picture,
        roles = this.roles,
    )

    is UsernameNotFound -> ApiError(NotFound.value, listOf("User with username '$parameter' not found"))
    is EmailNotFound -> ApiError(NotFound.value, listOf("User with email '$parameter' not found"))
    is EmailFound -> ApiSuccess("User with mail '$parameter' found")
    is IdNotFound -> ApiError(NotFound.value, listOf("User with id '$parameter' not found"))
    is UsernameFound -> ApiSuccess("User with username '$parameter' found")
    is SearchInfraError -> ApiError(HttpStatusCode.InternalServerError.value, listOf(this.error))
}
