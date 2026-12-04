package org.opira.bookapi.maintenance.covers

import com.mongodb.ErrorCategory
import com.mongodb.MongoCommandException
import com.mongodb.MongoWriteException
import com.mongodb.client.model.Filters
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.util.Date
import kotlin.time.Duration
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.domain.model.book.model.CoverSource

internal const val COVER_RUNS = "cover-copy-runs"
internal const val COVER_LEASES = "cover-copy-leases"
internal const val COVER_LOG = "cover-copy-log"
private const val LEASE_ID = "cover-backfill"

internal const val COVER_RUN_RUNNING = "RUNNING"
internal const val COVER_RUN_STOPPED = "STOPPED"
internal const val COVER_RUN_DONE = "DONE"
internal const val COVER_RUN_UNDONE = "UNDONE"
internal const val COVER_LOG_PENDING = "PENDING"
internal const val COVER_LOG_APPLIED = "APPLIED"
internal const val COVER_LOG_SKIPPED = "SKIPPED"
internal const val COVER_LOG_UNDONE = "UNDONE"

/** A run as stored: its source, where it is in the queue, what it has done so far. */
internal data class CoverRun(
    val id: String,
    val source: CoverSource?,
    val cursor: String?,
    val counts: Map<String, Long>,
    val status: String?,
)

/** One book a run changed (or was about to): its cover link, the copy's path, and its original cover before. */
internal data class CoverLogEntry(
    val runId: String,
    val bookId: String,
    val link: String,
    val path: String,
    val originalBefore: String?,
)

/**
 * The state of the cover backfill, kept in MongoDB so that it holds across pods and restarts:
 * - `cover-copy-leases`: one document, the lease. Only the run that holds an unexpired lease may work.
 * - `cover-copy-runs`: one document per run, with its source, cursor and counts, so a stopped run can be continued.
 * - `cover-copy-log`: one document per book changed, with what it was before, so a run can be undone.
 *
 * Every write is idempotent: a log entry is replaced by `(runId, bookId)` (unique index, migration 008), so a book
 * handled twice leaves one entry.
 */
internal class CoverBackfillStore(database: MongoDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val runs: MongoCollection<Document> = database.getCollection<Document>(COVER_RUNS)
    private val leases: MongoCollection<Document> = database.getCollection<Document>(COVER_LEASES)
    private val log: MongoCollection<Document> = database.getCollection<Document>(COVER_LOG)

    /**
     * Takes the lease for [runId], or keeps it when [runId] already holds it. False when another run holds a lease that
     * has not expired. The take is one conditional write, so two pods cannot both get it.
     */
    suspend fun tryAcquireLease(runId: String, owner: String, ttl: Duration): Boolean = try {
        val taken = leases.findOneAndUpdate(
            Filters.and(
                Filters.eq("_id", LEASE_ID),
                Filters.or(Filters.lt("expiresAt", Date(clock())), Filters.eq("runId", runId)),
            ),
            Updates.combine(
                Updates.set("runId", runId),
                Updates.set("owner", owner),
                Updates.set("expiresAt", expiry(ttl)),
            ),
            FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER),
        )
        taken?.getString("runId") == runId
    } catch (e: MongoCommandException) {
        if (ErrorCategory.fromErrorCode(e.errorCode) == ErrorCategory.DUPLICATE_KEY) false else throw e
    } catch (e: MongoWriteException) {
        if (e.error.category == ErrorCategory.DUPLICATE_KEY) false else throw e
    }

    /** Extends the lease. False when [runId] no longer holds it (another run took it after it expired). */
    suspend fun renewLease(runId: String, ttl: Duration): Boolean =
        leases.updateOne(
            Filters.and(Filters.eq("_id", LEASE_ID), Filters.eq("runId", runId)),
            Updates.set("expiresAt", expiry(ttl)),
        ).matchedCount == 1L

    suspend fun releaseLease(runId: String) {
        leases.deleteOne(Filters.and(Filters.eq("_id", LEASE_ID), Filters.eq("runId", runId)))
    }

    private fun expiry(ttl: Duration) = Date(clock() + ttl.inWholeMilliseconds)

    suspend fun startRun(runId: String, source: CoverSource) {
        runs.insertOne(
            Document("_id", runId)
                .append("startedAt", Date(clock()))
                .append("status", COVER_RUN_RUNNING)
                .append("source", source.settingName)
                .append("cursor", null)
                .append("counts", Document()),
        )
    }

    suspend fun findRun(runId: String): CoverRun? = runs.find(Filters.eq("_id", runId)).firstOrNull()?.let { doc ->
        CoverRun(
            id = runId,
            source = CoverSource.entries.firstOrNull { it.settingName == doc.getString("source") },
            cursor = doc.getString("cursor"),
            counts = doc.get("counts", Document::class.java).orEmpty()
                .mapValues { (_, value) -> if (value is Number) value.toLong() else 0L },
            status = doc.getString("status"),
        )
    }

    suspend fun markRunning(runId: String) {
        runs.updateOne(Filters.eq("_id", runId), Updates.set("status", COVER_RUN_RUNNING))
    }

    suspend fun saveProgress(runId: String, cursor: String?, counts: Map<String, Long>) {
        runs.updateOne(
            Filters.eq("_id", runId),
            Updates.combine(Updates.set("cursor", cursor), Updates.set("counts", Document(counts))),
        )
    }

    suspend fun finishRun(runId: String, status: String, reason: String?) {
        runs.updateOne(
            Filters.eq("_id", runId),
            Updates.combine(
                Updates.set("status", status),
                Updates.set("stopReason", reason),
                Updates.set("finishedAt", Date(clock())),
            ),
        )
    }

    /** Written before the book is changed, so a crash never leaves a change without its entry. */
    suspend fun recordPending(entry: CoverLogEntry) {
        log.replaceOne(
            Filters.and(Filters.eq("runId", entry.runId), Filters.eq("bookId", entry.bookId)),
            Document("runId", entry.runId)
                .append("bookId", entry.bookId)
                .append("link", entry.link)
                .append("path", entry.path)
                .append("originalBefore", entry.originalBefore)
                .append("status", COVER_LOG_PENDING)
                .append("at", Date(clock())),
            ReplaceOptions().upsert(true),
        )
    }

    suspend fun markEntry(runId: String, bookId: String, status: String) {
        log.updateOne(
            Filters.and(Filters.eq("runId", runId), Filters.eq("bookId", bookId)),
            Updates.set("status", status),
        )
    }

    /** The books [runId] changed and has not put back yet. */
    suspend fun appliedEntries(runId: String): List<CoverLogEntry> =
        log.find(Filters.and(Filters.eq("runId", runId), Filters.eq("status", COVER_LOG_APPLIED))).toList()
            .mapNotNull { doc ->
                val bookId = doc.getString("bookId")
                val link = doc.getString("link")
                val path = doc.getString("path")
                if (bookId != null && link != null && path != null) {
                    CoverLogEntry(runId, bookId, link, path, doc.getString("originalBefore"))
                } else {
                    null
                }
            }
}
