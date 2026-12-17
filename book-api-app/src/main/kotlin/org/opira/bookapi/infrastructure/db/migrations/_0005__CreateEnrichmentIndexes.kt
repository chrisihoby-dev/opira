package org.opira.bookapi.infrastructure.db.migrations

import arrow.core.raise.catch
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexModel
import com.mongodb.client.model.IndexOptions
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "005-create-enrichment-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val LOG_COLLECTION = "enrichment-log"
private const val ASCENDING_INDEX_ORDER = 1
private const val LOG_RUN_BOOK_INDEX = "enrichment_log_run_book_unique"

/**
 * The bulk enrichment keeps one log entry per record a run changed, found by run and record. The unique index makes a
 * record handled twice (a crash, then a resume) leave one entry. The run and lease collections need no index: they are
 * addressed by `_id`.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0005__CreateEnrichmentIndexes {

    private val logger = LoggerFactory.getLogger(_0005__CreateEnrichmentIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying enrichment log index migration...")
        database.getCollection(LOG_COLLECTION).createIndexes(
            listOf(
                IndexModel(
                    Document("runId", ASCENDING_INDEX_ORDER).append("bookId", ASCENDING_INDEX_ORDER),
                    IndexOptions().name(LOG_RUN_BOOK_INDEX).unique(true),
                ),
            ),
        )
        logger.info("Enrichment log index migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back enrichment log index migration...")
        catch({ database.getCollection(LOG_COLLECTION).dropIndex(LOG_RUN_BOOK_INDEX) }) { logger.warn("Rolling back the enrichment log index failed.", it) }
    }
}
