package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.ErrorCategory
import com.mongodb.MongoException
import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.max
import com.mongodb.client.model.Updates.set
import com.mongodb.client.model.Updates.setOnInsert
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.firstOrNull
import org.bson.conversions.Bson
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.UserEntity
import kotlin.time.Clock
import kotlin.time.Instant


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
     * Stores what one auth-server event says about an SSO user ([SsoUserSync]) in one atomic upsert on `authUserId`,
     * and returns the user as stored. A new user gets the event's fields, [SsoUserSync.usernameIfNew] and
     * [SsoUserSync.rolesIfNew]; a stored one gets only the fields the event carries, so a username, phone or address
     * the user set stays. `emailVerified` goes through `$max`: once true, an older "not confirmed" cannot undo it.
     *
     * The events of one sign-in arrive together, and two of them can both find no user and both try to insert it. A
     * unique index lets one in and refuses the other with a duplicate key: in tests the email index, which MongoDB
     * does not resolve on its own because the filter is on `authUserId`. So the refused one runs once more, when it
     * finds the user and updates it. A duplicate key on the second run (the email or username is another user's) is
     * rethrown.
     */
    suspend fun syncSsoUser(sync: SsoUserSync): UserEntity {
        val filter = eq(MongoUser::authUserId.name, sync.userId)
        val update = sync.toUpdate(Clock.System.now())
        val options = FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)
        val stored = try {
            usersCollection.findOneAndUpdate(filter, update, options)
        } catch (e: MongoException) {
            if (ErrorCategory.fromErrorCode(e.code) != ErrorCategory.DUPLICATE_KEY) throw e
            usersCollection.findOneAndUpdate(filter, update, options)
        }
        return checkNotNull(stored) { "Storing SSO user ${sync.userId} returned no document" }.toUserEntity()
    }

    /** Marks the email of the user [userId] as verified and returns the user, or `null` when it is not stored. */
    suspend fun markEmailVerified(userId: String): UserEntity? =
        usersCollection.findOneAndUpdate(
            eq(MongoUser::authUserId.name, userId),
            set(MongoUser::emailVerified.name, true),
            FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)
        )?.toUserEntity()

    /**
     * Deletes all users.
     */
    suspend fun deleteAll() = usersCollection.deleteMany(empty())
}

/** The update [MongoUserCommandRepository.syncSsoUser] applies: set what the event carries, defaults only on insert. */
private fun SsoUserSync.toUpdate(now: Instant): Bson = combine(
    buildList {
        add(set(MongoUser::email.name, email))
        add(max(MongoUser::emailVerified.name, emailVerified))
        add(set(MongoUser::updatedAt.name, now))
        add(setOnInsert(MongoUser::createdAt.name, now))
        add(setOnInsert(MongoUser::lastLoginDate.name, now))
        add(username?.let { set(MongoUser::username.name, it) } ?: setOnInsert(MongoUser::username.name, usernameIfNew))
        add(roles?.let { set(MongoUser::roles.name, it) } ?: setOnInsert(MongoUser::roles.name, rolesIfNew))
        firstName?.let { add(set(MongoUser::firstName.name, it)) }
        lastName?.let { add(set(MongoUser::lastName.name, it)) }
        picture?.let { add(set(MongoUser::profilePicture.name, it)) }
        phoneNumber?.let { add(set(MongoUser::phoneNumber.name, it)) }
        address?.let { add(set(MongoUser::address.name, it)) }
    }
)

private fun MongoUser.toUserEntity(): UserEntity = UserEntity(
    username = username,
    email = email,
    userId = authUserId,
    roles = roles,
    lastName = lastName,
    firstName = firstName,
    phoneNumber = phoneNumber,
    address = address,
    picture = profilePicture,
)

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
