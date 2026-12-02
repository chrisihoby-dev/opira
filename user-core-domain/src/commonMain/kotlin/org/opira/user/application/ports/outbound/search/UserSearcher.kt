package org.opira.user.application.ports.outbound.search

import org.opira.user.domain.core.UserSearchResultModel

fun interface UserSearcher {
    suspend operator fun invoke(
        searchTerm: String,
        page: Int,
        pageSize: Int
    ): UserSearchResultModel
}
