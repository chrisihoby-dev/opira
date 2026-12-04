package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "007-create-cover-copy-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val BOOKS_COLLECTION = "books"
private const val COLLECTED_BOOKS_COLLECTION = "collected-books"
private const val BOOKS_FIELD = "originalCover"
private const val COLLECTED_FIELD = "brut.originalCover"
const val BOOKS_ORIGINAL_COVER_INDEX = "books_original_cover"
const val COLLECTED_ORIGINAL_COVER_INDEX = "collected_books_original_cover"

/**
 * Before copying a collected cover, the book API asks which of a batch's cover links already have a copy: the books
 * and the collected records keeping that link as their original cover. These indexes answer it without reading every
 * record. They are partial: only the records with a copied cover carry the field, and only those are indexed.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0007__CreateCoverCopyIndexes {

    private val logger = LoggerFactory.getLogger(_0007__CreateCoverCopyIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the cover copy index migration...")
        database.createPartialIndex(BOOKS_COLLECTION, BOOKS_FIELD, BOOKS_ORIGINAL_COVER_INDEX)
        database.createPartialIndex(COLLECTED_BOOKS_COLLECTION, COLLECTED_FIELD, COLLECTED_ORIGINAL_COVER_INDEX)
        logger.info("Cover copy index migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back the cover copy index migration...")
        database.dropIndexIfPresent(BOOKS_COLLECTION, BOOKS_ORIGINAL_COVER_INDEX)
        database.dropIndexIfPresent(COLLECTED_BOOKS_COLLECTION, COLLECTED_ORIGINAL_COVER_INDEX)
    }
}

private fun MongoDatabase.dropIndexIfPresent(collection: String, name: String) {
    val indexes = getCollection(collection)
    if (indexes.listIndexes().any { it.getString("name") == name }) indexes.dropIndex(name)
}

private fun MongoDatabase.createPartialIndex(collection: String, field: String, name: String) {
    getCollection(collection).createIndex(
        Indexes.ascending(field),
        IndexOptions().name(name).partialFilterExpression(Filters.exists(field)),
    )
}
