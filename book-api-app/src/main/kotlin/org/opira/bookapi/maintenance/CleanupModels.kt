package org.opira.bookapi.maintenance

import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.bson.Document
import org.bson.types.ObjectId

internal const val SOURCE_SCRAP = "SCRAP"

/** The three collections the clean-up reads and changes, as plain documents (no model, no codec, no migration). */
internal class CleanupCollections(database: MongoDatabase) {
    val collected: MongoCollection<Document> = database.getCollection<Document>("collected-books")
    val failures: MongoCollection<Document> = database.getCollection<Document>("book-failures")
    val books: MongoCollection<Document> = database.getCollection<Document>("books")
}

/** One raw record of `collected-books`, reduced to what the clean-up decides on. */
internal data class StoredRecord(
    val id: ObjectId,
    val bookId: String,
    val isbn: String?,
    /** When the record was last written, in epoch milliseconds (falls back to its creation date, then its id). */
    val savedAt: Long,
    /** How many rows of `book-failures` point to this record. */
    val failureRows: Int,
    /** Whether a valid book with the same ISBN is stored in `books`. */
    val resolved: Boolean,
)

internal enum class RemovalReason { RESOLVED_WITH_FAILURE, RESOLVED_WITHOUT_FAILURE, DUPLICATE_PAGE }

/** A raw record to delete together with its failure rows. */
internal data class Removal(val record: StoredRecord, val reason: RemovalReason)

/**
 * The surviving record of a page gets the id the scraper now computes for that page, so the next scrape of the page
 * updates it. [failureFromBookId] is the failure row to copy onto [pageId] first (the page keeps one failure row).
 */
internal data class Rekey(val record: StoredRecord, val pageId: String, val failureFromBookId: String?)

/** What a run would do: the result of the read-only scan. */
internal data class CleanupPlan(
    val removals: List<Removal>,
    val rekeys: List<Rekey>,
    val recordsScanned: Long,
    val pagesMerged: Long,
    val duplicateFailureRowsRemoved: Long,
    /** Records that stay: no failure row and no valid book with their ISBN. Reported, never touched. */
    val unknownRecords: Long,
    val pagesWithSeveralIsbns: Long,
    /** Ids (never contents) of some of those pages, to look at by hand. */
    val sampleOfPagesWithSeveralIsbns: List<String>,
)

/** What a run did. [deletedRecords] and [deletedFailureRows] are the database's own counts (0 in a dry run). */
data class CleanupReport(
    val dryRun: Boolean,
    val recordsScanned: Long,
    val pagesMerged: Long,
    val duplicateRecordsRemoved: Long,
    val duplicateFailureRowsRemoved: Long,
    val recordsRekeyed: Long,
    val resolvedRecordsWithFailure: Long,
    val resolvedFailureRows: Long,
    val resolvedRecordsWithoutFailure: Long,
    val unknownRecords: Long,
    val pagesWithSeveralIsbns: Long,
    val sampleOfPagesWithSeveralIsbns: List<String>,
    val orphanFailureRows: Long,
    val deletedRecords: Long,
    val deletedFailureRows: Long,
) {
    fun toText(): String = buildString {
        appendLine(if (dryRun) "DRY RUN: nothing was changed. Run again with --apply to do it." else "APPLIED.")
        appendLine("Raw records scanned:                          $recordsScanned")
        appendLine("Duplicate scraped pages merged:               $pagesMerged")
        appendLine("  duplicate raw records removed:              $duplicateRecordsRemoved")
        appendLine("  duplicate failure rows removed:             $duplicateFailureRowsRemoved")
        appendLine("  surviving records given the page id:        $recordsRekeyed")
        appendLine("Resolved (ISBN already valid in books):")
        appendLine("  raw records that had a failure:             $resolvedRecordsWithFailure")
        appendLine("  their failure rows:                         $resolvedFailureRows")
        appendLine("  raw records without a failure:              $resolvedRecordsWithoutFailure")
        appendLine("Left alone (no failure, no valid book):       $unknownRecords")
        appendLine("Failure rows without a raw record (orphans):  $orphanFailureRows")
        appendLine("Pages whose scrapes show several ISBNs:       $pagesWithSeveralIsbns")
        if (sampleOfPagesWithSeveralIsbns.isNotEmpty()) {
            appendLine("  page ids to look at: ${sampleOfPagesWithSeveralIsbns.joinToString()}")
        }
        if (!dryRun) {
            appendLine("Deleted by the database: $deletedRecords raw records, $deletedFailureRows failure rows")
        }
    }
}
