package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.ErrorCategory
import com.mongodb.MongoException
import com.mongodb.client.model.Aggregates
import com.mongodb.client.model.Field
import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Updates.set
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.firstOrNull
import org.bson.Document
import org.bson.conversions.Bson
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUser
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.RegistrationResponse
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.UserEntity
import kotlin.time.Clock
import kotlin.time.Instant
import org.opira.user.domain.core.UserSaved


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
     *
     * Two users can have the same email in different capitals, stored before emails were kept in lower case. The one in
     * capitals keeps that spelling until a person decides whose address it is, and can still save everything else.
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

        try {
            replaceUser(userToSave)
        } catch (e: MongoException) {
            val sameEmail = existing?.email?.takeIf { it != userToSave.email && Email.of(it) == user.email }
            if (sameEmail == null || !e.isDuplicateKey()) throw e
            replaceUser(userToSave.copy(email = sameEmail))
        }
        return UserSaved
    }

    private suspend fun replaceUser(user: MongoUser) = usersCollection.replaceOne(
        filter = eq("authUserId", user.authUserId),
        replacement = user,
        options = ReplaceOptions().upsert(true)
    )

    /**
     * Stores what one auth-server event says about an SSO user ([SsoUserSync]) in one atomic upsert on `authUserId`,
     * and returns the user as stored. A new user gets the event's fields, a username and
     * [SsoUserSync.rolesIfNew]; a stored one gets only the fields the event carries, and the provider's name and picture
     * only if it has none, so what the user chose stays. `emailVerified` goes through `$max`: once true, an older "not
     * confirmed" cannot undo it.
     *
     * A unique index refuses a new user with a duplicate key in two cases, which look the same from here:
     * - the username is another user's, so the next attempt uses [SsoUserSync.usernameIfTaken];
     * - the events of one sign-in arrive together, and another one has just inserted the user. MongoDB does not resolve
     *   this on its own, because the index is not the one of the filter. The next attempt finds the user and updates it.
     *
     * Both can happen to the same event, one after the other, hence three attempts. A duplicate key on the third (the email
     * is another user's) is rethrown.
     */
    suspend fun syncSsoUser(sync: SsoUserSync): UserEntity {
        (val usernameIfNew, val usernameIfTaken) = sync
        for (username in listOf(usernameIfNew, usernameIfTaken)) {
            try {
                return upsertSsoUser(sync, username)
            } catch (e: MongoException) {
                if (!e.isDuplicateKey()) throw e
            }
        }
        return upsertSsoUser(sync, usernameIfTaken)
    }

    private suspend fun upsertSsoUser(sync: SsoUserSync, usernameIfNew: String): UserEntity {
        val stored = usersCollection.findOneAndUpdate(
            eq(MongoUser::authUserId.name, sync.userId),
            sync.toUpdate(Clock.System.now(), usernameIfNew),
            FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)
        )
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

internal fun MongoException.isDuplicateKey(): Boolean = ErrorCategory.fromErrorCode(code) == ErrorCategory.DUPLICATE_KEY

/**
 * The update [MongoUserCommandRepository.syncSsoUser] applies, with [usernameIfNew] for a user it creates. It is a pipeline
 * because several fields depend on what is stored; every expression of the one stage reads the user as it was before the event.
 */
private fun SsoUserSync.toUpdate(now: Instant, usernameIfNew: String): List<Bson> = listOf(
    Aggregates.set(
        buildList {
            add(replacing(MongoUser::email.name, email.value))
            add(Field(MongoUser::emailVerified.name, Document("\$max", listOf(stored(MongoUser::emailVerified.name), emailVerified))))
            add(replacing(MongoUser::updatedAt.name, now))
            add(ifNone(MongoUser::createdAt.name, now))
            add(ifNone(MongoUser::lastLoginDate.name, now))
            add(username?.let { replacing(MongoUser::username.name, it) } ?: ifNone(MongoUser::username.name, usernameIfNew))
            add(roles?.let { replacing(MongoUser::roles.name, it) } ?: ifNone(MongoUser::roles.name, rolesIfNew))
            firstNameIfNone?.let { add(ifUnnamed(MongoUser::firstName.name, it)) }
            lastNameIfNone?.let { add(ifUnnamed(MongoUser::lastName.name, it)) }
            pictureIfNone?.let { add(ifNone(MongoUser::profilePicture.name, it)) }
            phoneNumber?.let { add(replacing(MongoUser::phoneNumber.name, it)) }
            address?.let { add(replacing(MongoUser::address.name, it)) }
        }
    )
)

private fun stored(field: String) = "\$$field"

/** A value as it is: without `$literal`, a name starting with `$` would be read as a field of the user. */
private fun literal(value: Any) = Document("\$literal", value)

private fun replacing(field: String, value: Any) = Field(field, literal(value))

private fun ifNone(field: String, value: Any) = Field(field, Document("\$ifNull", listOf(stored(field), literal(value))))

/** First and last name go together: a user who has only one of them keeps it alone, not completed with the provider's. */
private fun ifUnnamed(field: String, value: String): Field<Document> {
    val anyName = Document("\$ifNull", listOf(stored(MongoUser::firstName.name), stored(MongoUser::lastName.name), null))
    return Field(field, Document("\$cond", listOf(Document("\$eq", listOf(anyName, null)), literal(value), stored(field))))
}

private fun MongoUser.toUserEntity(): UserEntity = UserEntity(
    username = username,
    email = checkNotNull(Email.of(email)) { "User $authUserId is stored without an email" },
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
        email = email.value,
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
