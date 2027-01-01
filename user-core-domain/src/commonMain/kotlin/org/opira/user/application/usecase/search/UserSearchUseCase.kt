package org.opira.user.application.usecase.search

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.EmailFound
import org.opira.user.domain.core.EmailNotFound
import org.opira.user.domain.core.IdNotFound
import org.opira.user.domain.core.SearchInfraError
import org.opira.user.domain.core.SearchResponse
import org.opira.user.domain.core.UsernameFound
import org.opira.user.domain.core.UsernameNotFound

private val logger = Logger.withTag("UserSearchUseCase")

/** The cause goes to the log only: a database error names the internal server, and these searches are public. */
private fun searchFailed(cause: Throwable): SearchResponse {
    logger.e(cause) { "A user search failed" }
    return SearchInfraError("The user search failed. Try again later.")
}

/** Searches for one user. An email is taken as it was typed: capitals and spaces around it do not matter, a blank one is nobody's. */
class UserSearchUseCase(private val userFinder: UserFinder) {
    suspend fun findUserById(id: String): SearchResponse =
        catch({
            userFinder.findUserById(id) ?: IdNotFound
        }) {
            searchFailed(it)
        }

    suspend fun findUserByEmail(email: String): SearchResponse =
        catch({
            Email.of(email)?.let { userFinder.findUserByEmail(it) } ?: EmailNotFound
        }) {
            searchFailed(it)
        }

    suspend fun findUserByUsername(username: String): SearchResponse =
        catch({
            userFinder.findUserByUsername(username) ?: UsernameNotFound
        }) {
            searchFailed(it)
        }

    suspend fun doesUsernameExist(username: String): SearchResponse =
        catch({
            if (userFinder.doesUsernameExist(username)) {
                UsernameFound
            } else {
                UsernameNotFound
            }
        }) {
            searchFailed(it)
        }

    suspend fun doesEmailExist(email: String): SearchResponse =
        catch({
            if (Email.of(email)?.let { userFinder.doesEmailExist(it) } == true) {
                EmailFound
            } else {
                EmailNotFound
            }
        }) {
            searchFailed(it)
        }
}
