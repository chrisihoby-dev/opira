package org.opira.user.application.ports.outbound.search

import org.opira.user.domain.core.User

interface UserFinder {
    suspend fun findUserById(id: String): User?
    suspend fun findUserByUsername(username: String): User?
    suspend fun findUserByEmail(email: String): User?
    suspend fun doesEmailExist(email: String): Boolean
    suspend fun doesUsernameExist(username: String): Boolean
}