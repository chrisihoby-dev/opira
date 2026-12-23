package org.opira.user.application.usecase.search

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.user.domain.core.UserSearchError
import org.opira.user.domain.core.UserSearchResultModel

private val logger = Logger.withTag("SearchUsersUseCase")

class SearchUsersUseCase(private val userSearcher: UserSearcher) {
    suspend fun execute(
        searchTerm: String,
        page: Int = 0,
        pageSize: Int = 10
    ): UserSearchResultModel =
        catch({
            userSearcher(searchTerm, page, pageSize)
        }) {
            logger.e(it) { "A search of users failed" }
            UserSearchError(message = "An unexpected error occurred while searching for users")
        }
}
