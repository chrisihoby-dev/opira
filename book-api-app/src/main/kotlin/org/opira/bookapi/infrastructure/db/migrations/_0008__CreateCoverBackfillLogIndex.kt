package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "008-create-cover-backfill-log-index"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val LOG_COLLECTION = "cover-copy-log"
const val COVER_BACKFILL_LOG_INDEX = "cover_copy_log_run_book"

/**
 * The cover backfill logs each book it changes, by run and book, so a run can be undone. This unique index keeps one
 * entry per run and book (a book handled twice, after a crash and a resume, leaves one entry) and answers the undo's
 * lookup of a run's entries.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0008__CreateCoverBackfillLogIndex {

    private val logger = LoggerFactory.getLogger(_0008__CreateCoverBackfillLogIndex::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the cover backfill log index migration...")
        database.getCollection(LOG_COLLECTION).createIndex(
            Indexes.ascending("runId", "bookId"),
            IndexOptions().name(COVER_BACKFILL_LOG_INDEX).unique(true),
        )
        logger.info("Cover backfill log index migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back the cover backfill log index migration...")
        val log = database.getCollection(LOG_COLLECTION)
        if (log.listIndexes().any { it.getString("name") == COVER_BACKFILL_LOG_INDEX }) log.dropIndex(COVER_BACKFILL_LOG_INDEX)
    }
}
