package org.opira.user.application.usecase.search

import kotlin.coroutines.cancellation.CancellationException
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.user.domain.core.UserSearchError
import org.opira.user.domain.core.UserSearchResultModel

class SearchUsersUseCase(private val userSearcher: UserSearcher) {
    suspend fun execute(
        searchTerm: String,
        page: Int = 0,
        pageSize: Int = 10
    ): UserSearchResultModel =
        runCatching {
            userSearcher(searchTerm, page, pageSize)
        }.getOrElse {
            if (it is CancellationException) throw it
            UserSearchError(
                message = "An unexpected error occurred while searching for users",
                cause = it.message
            )
        }
}
