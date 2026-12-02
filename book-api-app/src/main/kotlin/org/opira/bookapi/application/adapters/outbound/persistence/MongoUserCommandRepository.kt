package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.firstOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.UserEntity


/**
 * Persistence adapter handling user write operations against MongoDB.
 *
 * Exposes simple methods to insert and create users and a higher-level `saveUser`
 * used by the sign-up flow. Mapping between domain and persistence models is
 * centralized in private helpers below.
 */
class MongoUserCommandRepository(database: MongoDatabase) {
    private val usersCollection = database.getCollection<MongoUser>("users")

    /**
     * Inserts a raw persistence [MongoUser] document.
     */
    suspend fun insertClient(mongoUser: MongoUser) = usersCollection.insertOne(mongoUser)



    /**
     * Persists or updates a user built from [UserEntity] and echoes the same [UserEntity]
     * as a domain-friendly response.
     *
     * Uses the `authUserId` as the unique key for replacement. Ensures the `_id` is preserved
     * to avoid MongoDB immutability errors.
     */
    suspend fun saveUser(user: UserEntity): RegistrationResponse {
        val userId = user.userId.toString()
        val mongoUser = user.toMongoUser()

        // Find existing to preserve the internal MongoDB _id and other immutable fields
        val existing = usersCollection.find(eq("authUserId", userId)).firstOrNull()
        val userToSave = if (existing != null) {
            mongoUser.copy(
                id = existing.id,
                createdAt = existing.createdAt ?: mongoUser.createdAt,
                lastLoginDate = existing.lastLoginDate ?: mongoUser.lastLoginDate,
                emailVerified = existing.emailVerified
            )
        } else {
            mongoUser
        }

        usersCollection.replaceOne(
            filter = eq("authUserId", userId),
            replacement = userToSave,
            options = ReplaceOptions().upsert(true)
        )
        return user
    }



    /**
     * Deletes all users.
     */
    suspend fun deleteAll() = usersCollection.deleteMany(empty())
}

/**
 * Maps a domain [UserEntity] directly to a persistence [MongoUser], initializing
 * default flags. Timestamps are automatically initialized by MongoUser defaults.
 */
private fun UserEntity.toMongoUser(): MongoUser {
    return MongoUser(
        username = username,
        email = email,
        firstName = firstName,
        lastName = lastName,
        profilePicture = picture,
        authUserId = userId.toString(),
        emailVerified = false,
        roles = roles,
        phoneNumber = phoneNumber,
        address = address
    )
}
