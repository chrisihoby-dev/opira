package org.opira.user.application.ports.outbound.search

import org.opira.user.domain.core.Email
import org.opira.user.domain.core.User

interface UserFinder {
    suspend fun findUserById(id: String): User?
    suspend fun findUserByUsername(username: String): User?
    suspend fun findUserByEmail(email: Email): User?
    suspend fun doesEmailExist(email: Email): Boolean
    suspend fun doesUsernameExist(username: String): Boolean
}