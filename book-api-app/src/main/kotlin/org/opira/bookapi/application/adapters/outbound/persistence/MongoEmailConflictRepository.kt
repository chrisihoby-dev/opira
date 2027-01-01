package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.nin
import com.mongodb.client.model.Sorts.ascending
import com.mongodb.client.model.UpdateOneModel
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import com.mongodb.client.model.Updates.setOnInsert
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Instant
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.bson.codecs.pojo.annotations.BsonId
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.EmailConflict

/** An [EmailConflict] as stored: one per user, whose id is the document's, so no index has to be created for it. */
data class StoredEmailConflict(
    @BsonId val userId: String,
    val email: String,
    val heldByUserId: String,
    val heldByUsername: String?,
    val holderHasAccount: Boolean,
    val since: Instant,
)

/** Stores the users no repair can store, until a person decides. */
class MongoEmailConflictRepository(database: MongoDatabase) {
    private val conflictCollection = database.getCollection<StoredEmailConflict>("email_conflicts")

    /**
     * Makes [conflicts] the stored ones. One that is known keeps the date it was first seen; one that is not listed any more
     * is removed.
     */
    suspend fun saveConflicts(conflicts: List<EmailConflict>): List<EmailConflict> {
        conflictCollection.deleteMany(nin("_id", conflicts.map { it.userId }))
        if (conflicts.isNotEmpty()) conflictCollection.bulkUpsertRetryingDuplicateKey(conflicts.map(::upsertOf))
        return findConflicts()
    }

    suspend fun findConflicts(): List<EmailConflict> =
        conflictCollection.find().sort(ascending(StoredEmailConflict::since.name)).map { it.toDomain() }.toList()

    private fun upsertOf(conflict: EmailConflict) = UpdateOneModel<StoredEmailConflict>(
        eq("_id", conflict.userId),
        combine(
            set(StoredEmailConflict::email.name, conflict.email.value),
            set(StoredEmailConflict::heldByUserId.name, conflict.heldByUserId),
            set(StoredEmailConflict::heldByUsername.name, conflict.heldByUsername),
            set(StoredEmailConflict::holderHasAccount.name, conflict.holderHasAccount),
            setOnInsert(StoredEmailConflict::since.name, conflict.since),
        ),
        UpdateOptions().upsert(true),
    )
}

private fun StoredEmailConflict.toDomain() = EmailConflict(
    userId = userId,
    email = checkNotNull(Email.of(email)) { "The conflict of user $userId is stored without an email" },
    heldByUserId = heldByUserId,
    heldByUsername = heldByUsername,
    holderHasAccount = holderHasAccount,
    since = since,
)
