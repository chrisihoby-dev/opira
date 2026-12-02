package org.opira.bookapi.maintenance

import com.mongodb.client.model.Filters
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.Updates
import kotlinx.coroutines.flow.firstOrNull
import org.bson.Document
import org.slf4j.LoggerFactory

/** What the database says it deleted. */
internal data class Deleted(val records: Long = 0, val failureRows: Long = 0) {
    operator fun plus(other: Deleted) = Deleted(records + other.records, failureRows + other.failureRows)
}

/**
 * Applies a [CleanupPlan], in an order that never leaves a failure row pointing at a missing record:
 * 1. copy the failure row that a merged page keeps onto the page id;
 * 2. delete failure rows, then the raw records, of everything removed (in batches);
 * 3. give the surviving record the page id (after step 2, so a removed record that already had that id is gone);
 * 4. delete the survivor's old failure row.
 *
 * Every step is idempotent, so a run that stops half way is finished by running it again. The only leftover a crash
 * can cause is a failure row without a record, which the report counts.
 */
internal class CleanupExecutor(private val collections: CleanupCollections, private val batchSize: Int) {
    private val logger = LoggerFactory.getLogger(CleanupExecutor::class.java)

    suspend fun execute(plan: CleanupPlan): Deleted {
        plan.rekeys.forEach { copyFailureRow(it) }
        val movedFailureRows = plan.rekeys.count { it.failureFromBookId != null }
        logger.info("Step 1 done: failure rows of {} merged pages copied to the page id", movedFailureRows)

        val keepBookIds = plan.rekeys.map { it.pageId }.toSet()
        val removed = plan.removals.chunked(batchSize).fold(Deleted()) { total, batch ->
            total + deleteRemovals(batch, keepBookIds)
        }
        logger.info("Step 2 done: {} raw records and {} failure rows deleted", removed.records, removed.failureRows)

        plan.rekeys.filter { it.record.bookId != it.pageId }.forEach { renameRecord(it) }
        logger.info("Step 3 done: {} records given the page id", plan.rekeys.count { it.record.bookId != it.pageId })

        val oldFailures = plan.rekeys.filter { it.record.bookId != it.pageId && it.record.failureRows > 0 }
            .map { it.record.bookId }
        val movedOn = oldFailures.chunked(batchSize).sumOf { batch ->
            collections.failures.deleteMany(Filters.`in`("bookId", batch)).deletedCount
        }
        logger.info("Step 4 done: {} old failure rows deleted", movedOn)
        return removed + Deleted(failureRows = movedOn)
    }

    /** Copies the failure row to keep onto the page id. The page id is unique per page, so this is an upsert. */
    private suspend fun copyFailureRow(rekey: Rekey) {
        val fromBookId = rekey.failureFromBookId ?: return
        val source = collections.failures
            .find(Filters.and(Filters.eq("bookId", fromBookId), Filters.eq("source", SOURCE_SCRAP)))
            .firstOrNull() ?: return
        val copy = Document(source).apply {
            remove("_id")
            put("bookId", rekey.pageId)
        }
        collections.failures.replaceOne(
            Filters.and(Filters.eq("bookId", rekey.pageId), Filters.eq("source", SOURCE_SCRAP)),
            copy,
            ReplaceOptions().upsert(true),
        )
    }

    /** Failure rows first, then raw records. A failure row on a page id that is being kept is not touched. */
    private suspend fun deleteRemovals(batch: List<Removal>, keepBookIds: Set<String>): Deleted {
        val failureRows = collections.failures
            .deleteMany(Filters.`in`("bookId", batch.map { it.record.bookId }.filterNot { it in keepBookIds }))
            .deletedCount
        val records = collections.collected
            .deleteMany(Filters.`in`("_id", batch.map { it.record.id }))
            .deletedCount
        return Deleted(records, failureRows)
    }

    private suspend fun renameRecord(rekey: Rekey) {
        collections.collected.updateOne(
            Filters.eq("_id", rekey.record.id),
            Updates.set("brut.bookId", rekey.pageId),
        )
    }
}
