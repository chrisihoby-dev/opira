package org.opira.bookapi.maintenance

import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import org.bson.BsonType
import org.bson.Document
import org.opira.bookapi.maintenance.RemovalReason.DUPLICATE_PAGE
import org.opira.bookapi.maintenance.RemovalReason.RESOLVED_WITHOUT_FAILURE
import org.opira.bookapi.maintenance.RemovalReason.RESOLVED_WITH_FAILURE
import org.slf4j.LoggerFactory

private const val DEFAULT_BATCH_SIZE = 1000

/**
 * Maintenance operation that cleans the data stored before the collected-books lifecycle existed:
 * 1. a scraped page stored several times keeps its newest record, which gets the page id the scraper now computes,
 *    and one failure row; the other records and failure rows go;
 * 2. a record whose ISBN is already valid in `books` goes with its failure rows, with or without a
 *    failure;
 * 3. anything else stays. Records with no failure and no valid book are only counted.
 *
 * A dry run (the default) reads and reports, and changes nothing. It never logs or prints record contents.
 * Pause scraping while it runs: a record written meanwhile is simply handled by the next run.
 */
class CollectedBooksCleanup(database: MongoDatabase, private val batchSize: Int = DEFAULT_BATCH_SIZE) {
    private val logger = LoggerFactory.getLogger(CollectedBooksCleanup::class.java)
    private val collections = CleanupCollections(database)

    suspend fun run(apply: Boolean): CleanupReport {
        val plan = CollectedBooksScan(collections, batchSize).plan()
        logger.info("Scanned {} raw records ({})", plan.recordsScanned, if (apply) "applying" else "dry run")
        val deleted = if (apply) CleanupExecutor(collections, batchSize).execute(plan) else Deleted()
        return plan.toReport(dryRun = !apply, deleted = deleted, orphans = countOrphanFailureRows())
    }

    /** Failure rows whose record is missing. Counted after the run, so a crash leftover shows here. Never deleted. */
    private suspend fun countOrphanFailureRows(): Long {
        var orphans = 0L
        val buffer = ArrayList<String>(batchSize)
        collections.failures.find(Filters.type("bookId", BsonType.STRING))
            .projection(Projections.include("bookId"))
            .collect { failure ->
                buffer += failure.getString("bookId")
                if (buffer.size >= batchSize) {
                    orphans += countMissingRecords(buffer)
                    buffer.clear()
                }
            }
        if (buffer.isNotEmpty()) orphans += countMissingRecords(buffer)
        return orphans
    }

    private suspend fun countMissingRecords(bookIds: List<String>): Int {
        val present = collections.collected.find(Filters.`in`("brut.bookId", bookIds))
            .projection(Projections.include("brut.bookId"))
            .toList()
            .mapNotNull { it.get("brut", Document::class.java)?.getString("bookId") }
            .toSet()
        return bookIds.count { it !in present }
    }

    private fun CleanupPlan.toReport(dryRun: Boolean, deleted: Deleted, orphans: Long): CleanupReport {
        fun records(reason: RemovalReason) = removals.filter { it.reason == reason }
        return CleanupReport(
            dryRun = dryRun,
            recordsScanned = recordsScanned,
            pagesMerged = pagesMerged,
            duplicateRecordsRemoved = records(DUPLICATE_PAGE).size.toLong(),
            duplicateFailureRowsRemoved = duplicateFailureRowsRemoved,
            recordsRekeyed = rekeys.count { it.record.bookId != it.pageId }.toLong(),
            resolvedRecordsWithFailure = records(RESOLVED_WITH_FAILURE).size.toLong(),
            resolvedFailureRows = records(RESOLVED_WITH_FAILURE).sumOf { it.record.failureRows }.toLong(),
            resolvedRecordsWithoutFailure = records(RESOLVED_WITHOUT_FAILURE).size.toLong(),
            unknownRecords = unknownRecords,
            pagesWithSeveralIsbns = pagesWithSeveralIsbns,
            sampleOfPagesWithSeveralIsbns = sampleOfPagesWithSeveralIsbns,
            orphanFailureRows = orphans,
            deletedRecords = deleted.records,
            deletedFailureRows = deleted.failureRows,
        )
    }
}
