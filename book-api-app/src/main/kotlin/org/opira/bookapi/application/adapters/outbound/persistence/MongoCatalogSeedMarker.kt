package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.util.Date
import org.bson.Document

private const val SEED_STATE_COLLECTION = "seed-state"
private const val CATALOG_SEED_ID = "catalog-seed-v1"

/**
 * Remembers, in the database itself, that the bundled catalogue was applied: a wiped database is seeded again, and a
 * database that already has the marker is left alone. The marker is one document whose `_id` is the seed's version, so
 * no index is needed, and writing it twice leaves one.
 */
class MongoCatalogSeedMarker(database: MongoDatabase) {
    private val collection = database.getCollection<Document>(SEED_STATE_COLLECTION)

    suspend fun isApplied(): Boolean = collection.countDocuments(eq("_id", CATALOG_SEED_ID)) > 0

    suspend fun markApplied() {
        val marker = Document("_id", CATALOG_SEED_ID).append("appliedAt", Date())
        collection.replaceOne(eq("_id", CATALOG_SEED_ID), marker, ReplaceOptions().upsert(true))
    }
}
