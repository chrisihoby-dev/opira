package org.opira.user.application.usecase.search

import arrow.core.raise.catch
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.domain.core.EmailFound
import org.opira.user.domain.core.EmailNotFound
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.SearchResponse
import org.opira.user.domain.core.UsernameFound
import org.opira.user.domain.core.UsernameNotFound

class UserSearchUseCase(private val userFinder: UserFinder) {
    suspend fun findUserById(id: String): SearchResponse =
        catch({
            userFinder.findUserById(id) ?: IdNotFound
        }) {
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun findUserByEmail(email: String): SearchResponse =
        catch({
            userFinder.findUserByEmail(email) ?: EmailNotFound
        }) {
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun findUserByUsername(username: String): SearchResponse =
        catch({
            userFinder.findUserByUsername(username) ?: UsernameNotFound
        }) {
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun doesUsernameExist(username: String): SearchResponse =
        catch({
            if (userFinder.doesUsernameExist(username)) {
                UsernameFound
            } else {
                UsernameNotFound
            }
        }) {
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun doesEmailExist(email: String): SearchResponse =
        catch({
            if (userFinder.doesEmailExist(email)) {
                EmailFound
            } else {
                EmailNotFound
            }
        }) {
            return SearchInfraError(it.message.orEmpty())
        }
}
