package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoCollection
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.type
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.Projections.include
import com.mongodb.client.model.Sorts.descending
import com.mongodb.client.model.Updates.set
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.BsonType
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "011-one-owner-per-push-token"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val SETTINGS_COLLECTION = "notification_settings"
private const val ID_FIELD = "_id"
private const val TOKEN_FIELD = "fcmToken"
private const val LAST_UPDATED_FIELD = "lastUpdated"
const val PUSH_TOKEN_INDEX = "notification_settings_push_token"

/**
 * A push token names one device, which belongs to the last user who registered it. Two users who registered it at the same
 * moment both kept it, and one received the other's notifications. The index makes that impossible; it leaves out the
 * settings without a token, of which there are many.
 *
 * It cannot be created while two users share a token, so each token first goes to the settings saved last. The others lose
 * the token only: their phone registers it again the next time they open the app on it.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0011__OneOwnerPerPushToken {

    private val logger = LoggerFactory.getLogger(_0011__OneOwnerPerPushToken::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the push token owner migration...")
        val settings = database.getCollection(SETTINGS_COLLECTION)
        val released = settings.releaseSharedTokens()
        settings.createIndex(
            Indexes.ascending(TOKEN_FIELD),
            IndexOptions().name(PUSH_TOKEN_INDEX).unique(true).partialFilterExpression(type(TOKEN_FIELD, BsonType.STRING)),
        )
        logger.info("Push token owner migration applied successfully: {} shared token(s) released.", released)
    }

    /** How many settings lost their token because another user's, saved later, have the same one. */
    private fun MongoCollection<Document>.releaseSharedTokens(): Long {
        val latestFirst = find(type(TOKEN_FIELD, BsonType.STRING))
            .projection(include(TOKEN_FIELD))
            .sort(descending(LAST_UPDATED_FIELD, ID_FIELD))
            .toList()
        val kept = latestFirst.distinctBy { it.getString(TOKEN_FIELD) }.toSet()
        return latestFirst.filterNot { it in kept }.sumOf {
            updateOne(and(eq(ID_FIELD, it[ID_FIELD]), eq(TOKEN_FIELD, it[TOKEN_FIELD])), set(TOKEN_FIELD, null)).modifiedCount
        }
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back the push token owner migration...")
        val settings = database.getCollection(SETTINGS_COLLECTION)
        if (settings.listIndexes().any { it.getString("name") == PUSH_TOKEN_INDEX }) settings.dropIndex(PUSH_TOKEN_INDEX)
    }
}
