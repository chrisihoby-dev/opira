package org.opira.common.adapters.outbound.user.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Marker interface for polymorphic user search responses coming from the API.
 */
@Serializable
sealed interface UserSearchResponse

/**
 * Paginated response for user items.
 */
@Serializable
@SerialName("UserSearchResult")
data class UserSearchPagedResponse(
    val items: List<UserDto>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
) : UserSearchResponse

/**
 * Error payload returned when the user search request fails.
 */
@Serializable
@SerialName("UserSearchError")
data class UserSearchErrorDto(
    val message: String,
    val cause: String? = null
) : UserSearchResponse
