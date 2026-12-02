package org.opira.bookapi.maintenance.enrichment

import java.util.Date
import kotlin.time.Duration
import org.bson.Document
import org.slf4j.LoggerFactory

/** What an undo did. [refusal] is set when it did nothing. */
internal data class UndoReport(
    val runId: String,
    val restored: Long = 0,
    val booksRemoved: Long = 0,
    val refusal: String? = null,
) {
    fun toText(): String = refusal?.let { "Undo of $runId REFUSED: $it" }
        ?: "Undo of $runId: $restored records restored, $booksRemoved valid books removed."
}

/**
 * Puts the records of a run back as they were when the run first touched them: the raw record and the failure row from
 * the log's snapshot, and the removal of the valid book the run created. A valid book that existed before the run is
 * never removed (its ISBN was stored, or it was created before the run started).
 *
 * Meant to be used right after a run is reviewed: a record an admin edited since the run is restored to its state
 * before the run, which discards that edit.
 *
 * It takes the lease under its own holder name, so it never overlaps a running enrichment.
 */
internal class EnrichmentUndo(
    private val store: EnrichmentStore,
    private val records: EnrichmentRecords,
    private val leaseTtl: Duration,
    private val owner: String,
) {
    private val logger = LoggerFactory.getLogger(EnrichmentUndo::class.java)

    suspend fun undo(runId: String): UndoReport {
        val run = store.findRun(runId) ?: return UndoReport(runId, refusal = "There is no run with this id.")
        val holder = "undo-$runId"
        if (!store.tryAcquireLease(holder, owner, leaseTtl)) {
            return UndoReport(runId, refusal = "Another run holds the lease.")
        }
        try {
            val entries = store.entriesOf(runId).filter { it.getString("status") != LOG_UNDONE }
            var restored = 0L
            var removed = 0L
            entries.forEach { entry ->
                if (restore(entry, run)) removed++
                restored++
                store.markEntryUndone(runId, entry.getString("bookId"))
            }
            store.finishRun(runId, RUN_UNDONE, null)
            logger.info("Undid run {}: {} records restored, {} books removed", runId, restored, removed)
            return UndoReport(runId, restored, removed)
        } finally {
            store.releaseLease(holder)
        }
    }

    /** Restores one entry; returns whether the valid book it created was removed. */
    private suspend fun restore(entry: Document, run: StoredRun): Boolean {
        val before = entry.get("before", Document::class.java)
        records.restore(RecordSnapshot(before?.get("record", Document::class.java), before?.get("failure", Document::class.java)))
        val isbn = entry.getString("isbn")
        val createdByRun = entry.getBoolean("savedAsValid", false) && !entry.getBoolean("isbnStoredBefore", true)
        return createdByRun && isbn != null && records.deleteBookCreatedSince(isbn, Date(run.startedAt.time))
    }
}
