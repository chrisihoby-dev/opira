package org.opira.user.application.usecase.search

import kotlin.coroutines.cancellation.CancellationException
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
        runCatching {
            userFinder.findUserById(id) ?: IdNotFound
        }.getOrElse {
            if (it is CancellationException) throw it
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun findUserByEmail(email: String): SearchResponse =
        runCatching {
            userFinder.findUserByEmail(email) ?: EmailNotFound
        }.getOrElse {
            if (it is CancellationException) throw it
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun findUserByUsername(username: String): SearchResponse =
        runCatching {
            userFinder.findUserByUsername(username) ?: UsernameNotFound
        }.getOrElse {
            if (it is CancellationException) throw it
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun doesUsernameExist(username: String): SearchResponse =
        runCatching {
            if (userFinder.doesUsernameExist(username)) {
                UsernameFound
            } else {
                UsernameNotFound
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            return SearchInfraError(it.message.orEmpty())
        }

    suspend fun doesEmailExist(email: String): SearchResponse =
        runCatching {
            if (userFinder.doesEmailExist(email)) {
                EmailFound
            } else {
                EmailNotFound
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            return SearchInfraError(it.message.orEmpty())
        }
}
