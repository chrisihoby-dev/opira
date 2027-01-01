package org.opira.user.domain.core

sealed interface SearchResponse
data class User(
    val createdAt: String? = null,
    val email: Email? = null,
    val emailVerified: Boolean = false,
    val firstName: String? = null,
    val lastIp: String? = null,
    val lastLogin: String? = null,
    val name: String? = null,
    val username: String? = null,
    val picture: String? = null,
    val updatedAt: String? = null,
    val userId: String? = null,
    val roles: List<String> = emptyList(),
    val phoneNumber: String? = null,
    val address: String? = null,
) : SearchResponse

/** The user as an entity, or `null` for a user without an email: an entity always has one. */
fun User.toUserEntity(): UserEntity? = email?.let {
    UserEntity(
        username = username,
        email = it,
        userId = userId,
        roles = roles,
        lastName = name,
        firstName = firstName,
        phoneNumber = phoneNumber,
        address = address,
        picture = picture,
    )
}

data object EmailFound : SearchResponse
data object UsernameFound : SearchResponse
data object IdNotFound : SearchResponse
data object EmailNotFound : SearchResponse
data object UsernameNotFound : SearchResponse
data class SearchInfraError(
    val error: String,
) : SearchResponse

