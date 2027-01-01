package org.opira.bookapi.application.adapters.inbound.user.service.mappers

import org.opira.common.adapters.outbound.user.dtos.UserDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchErrorDto
import org.opira.common.adapters.outbound.user.dtos.UserSearchPagedResponse
import org.opira.common.adapters.outbound.user.dtos.UserSearchResponse
import org.opira.user.domain.core.UserSearchError
import org.opira.user.domain.core.UserSearchResultModel
import org.opira.user.domain.core.UsersResult

/**
 * Maps domain-level [UserSearchResultModel] into transport-layer [UserSearchResponse].
 */
fun userResultToUserSearchResponse(userResult: UserSearchResultModel): UserSearchResponse =
    when (userResult) {
        is UsersResult -> UserSearchPagedResponse(
            items = userResult.users.map { user ->
                UserDto(
                    createdAt = user.createdAt,
                    email = user.email?.value,
                    emailVerified = user.emailVerified,
                    firstName = user.firstName,
                    lastIp = user.lastIp,
                    lastLogin = user.lastLogin,
                    name = user.name,
                    username = user.username,
                    picture = user.picture,
                    updatedAt = user.updatedAt,
                    userId = user.userId,
                    roles = user.roles,
                    phoneNumber = user.phoneNumber,
                    address = user.address
                )
            },
            currentPage = userResult.currentPage,
            pageSize = userResult.pageSize,
            totalCount = userResult.totalCount,
            totalPages = userResult.totalPages,
            hasNext = userResult.hasNext,
            hasPrevious = userResult.hasPrevious
        )

        is UserSearchError -> UserSearchErrorDto(
            message = userResult.message,
            cause = userResult.cause
        )
    }
