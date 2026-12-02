package org.opira.user.domain.core

sealed interface UserSearchResultModel

data class UsersResult(
    val users: List<User>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
) : UserSearchResultModel

data class UserSearchError(
    val message: String,
    val cause: String? = null
) : UserSearchResultModel
