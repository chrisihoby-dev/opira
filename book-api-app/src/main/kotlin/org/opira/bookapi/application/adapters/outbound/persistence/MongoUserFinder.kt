package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.`in`
import com.mongodb.client.model.Filters.or
import com.mongodb.client.model.Filters.regex
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.math.ceil
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.application.ports.outbound.search.UserSearcher
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserSearchError
import org.opira.user.domain.core.UserSearchResultModel
import org.opira.user.domain.core.UsersResult
import java.util.regex.Pattern
import org.slf4j.LoggerFactory

/**
 * Persistence adapter implementing [UserFinder] and [UserSearcher] against MongoDB.
 *
 * Provides find-by-id/username/email operations, existence checks, and paginated searches
 * used by the web API and domain use cases. Maps persistence [MongoUser] documents to domain [User].
 */
class MongoUserFinder(database: MongoDatabase) : UserFinder, UserSearcher {
    private val logger = LoggerFactory.getLogger(MongoUserFinder::class.java)
    private val usersCollection = database.getCollection<MongoUser>("users")

    override suspend operator fun invoke(searchTerm: String, page: Int, pageSize: Int): UserSearchResultModel =
        catch({
            val isSearch = searchTerm.isNotBlank()

            val filter = if (isSearch) {
                // Use a case-insensitive regex for partial matching, safely quoted to prevent ReDoS / regex injection
                val pattern = "(?i)${Pattern.quote(searchTerm.trim())}"
                or(
                    regex("username", pattern),
                    regex("email", pattern),
                    regex("firstName", pattern),
                    regex("lastName", pattern),
                    regex("phoneNumber", pattern),
                    regex("address", pattern)
                )
            } else {
                empty()
            }

            val totalCount = usersCollection.countDocuments(filter)
            val totalPages = if (totalCount == 0L) 0 else ceil(totalCount.toDouble() / pageSize).toInt()

            val skip = page * pageSize
            val mongoUsers = usersCollection.find(filter)
                .skip(skip)
                .limit(pageSize)
                .toList()

            UsersResult(
                users = mongoUsers.map(::mongoUserToUser),
                currentPage = page,
                pageSize = pageSize,
                totalCount = totalCount,
                totalPages = totalPages,
                hasNext = page < totalPages - 1,
                hasPrevious = page > 0
            )
        }) {
            logger.error("Error occurred while searching users with term '$searchTerm': ${it.message}", it)
            UserSearchError("Failed to search users from database")
        }

    /**
     * Finds a user by identity provider id.
     */
    override suspend fun findUserById(id: String): User? =
        usersCollection.find(eq("authUserId", id))
            .firstOrNull()?.let(::mongoUserToUser)


    /**
     * Finds a user by username.
     */
    override suspend fun findUserByUsername(username: String): User? =
        usersCollection.find(eq("username", username))
            .firstOrNull()?.let(::mongoUserToUser)

    /**
     * Finds a user by email address.
     */
    override suspend fun findUserByEmail(email: Email): User? =
        usersCollection.find(eq("email", email.value))
            .firstOrNull()?.let(::mongoUserToUser)

    /**
     * Finds the users that have one of these [userIds] or one of these [emails].
     */
    suspend fun findUsers(userIds: List<String>, emails: List<Email>): List<User> =
        usersCollection.find(or(`in`("authUserId", userIds), `in`("email", emails.map { it.value }))).map(::mongoUserToUser).toList()

    /**
     * Checks whether the given email exists.
     */
    override suspend fun doesEmailExist(email: Email): Boolean =
        usersCollection.find(eq("email", email.value)).firstOrNull() != null


    /**
     * Checks whether the given username exists.
     */
    override suspend fun doesUsernameExist(username: String): Boolean =
        usersCollection.find(eq("username", username)).firstOrNull() != null
}

/**
 * Maps a persistence [MongoUser] document to a domain [User], formatting timestamps as ISO-8601.
 */
private fun mongoUserToUser(mongoUser: MongoUser): User = User(
    username = mongoUser.username,
    email = Email.of(mongoUser.email),
    firstName = mongoUser.firstName,
    name = mongoUser.lastName,
    picture = mongoUser.profilePicture,
    userId = mongoUser.authUserId,
    createdAt = mongoUser.createdAt?.toString(),
    lastLogin = mongoUser.lastLoginDate?.toString(),
    updatedAt = mongoUser.updatedAt?.toString(),
    emailVerified = mongoUser.emailVerified,
    lastIp = mongoUser.lastIp,
    roles = mongoUser.roles,
    phoneNumber = mongoUser.phoneNumber,
    address = mongoUser.address
)
