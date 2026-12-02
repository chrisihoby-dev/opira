package org.opira.bookapi.maintenance.enrichment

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
import org.opira.book.domain.model.book.model.MissingField

private const val RUNS = "enrichment-runs"
private const val LEASES = "enrichment-leases"
private const val LOG = "enrichment-log"
private const val LEASE_ID = "bulk-enrichment"

internal const val RUN_RUNNING = "RUNNING"
internal const val RUN_STOPPED = "STOPPED"
internal const val RUN_DONE = "DONE"
internal const val RUN_UNDONE = "UNDONE"
internal const val LOG_PENDING = "PENDING"
internal const val LOG_APPLIED = "APPLIED"
internal const val LOG_UNDONE = "UNDONE"

/** A run as stored: enough to continue it exactly where it stopped. */
internal data class StoredRun(
    val id: String,
    val filter: EnrichmentFilter,
    val sources: Set<EnrichmentSource>,
    val cursor: String?,
    val counts: Map<String, Long>,
    val status: String,
    val startedAt: Date,
    val stage: EnrichmentStage = EnrichmentStage.CATALOG,
)

/** The state of a record before the run touched it, so that the run can be undone. */
internal data class RecordSnapshot(val record: Document?, val failure: Document?)

/** One record the run decided to change. [fields] lists each accepted value and where it came from. */
internal data class LogEntry(
    val runId: String,
    val bookId: String,
    val failureId: String,
    val complete: Boolean,
    val fields: List<LoggedField>,
    val before: RecordSnapshot,
    val isbn: String?,
    val isbnStoredBefore: Boolean,
)

internal data class LoggedField(val field: MissingField, val origin: String, val source: String?)

/**
 * The state of the bulk enrichment, kept in MongoDB so that it holds across pods and restarts:
 * - `enrichment-leases`: one document, the lease. Only the run that holds an unexpired lease may work.
 * - `enrichment-runs`: one document per run, with its filter, cursor and counts, so a stopped run can be continued.
 * - `enrichment-log`: one document per record changed, with the record as it was before, so a run can be undone.
 *
 * Every write is idempotent: a log entry is replaced by `(runId, bookId)`, so a record handled twice (a crash between
 * two steps, then a resume) leaves one entry.
 */
internal class EnrichmentStore(database: MongoDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val runs: MongoCollection<Document> = database.getCollection<Document>(RUNS)
    private val leases: MongoCollection<Document> = database.getCollection<Document>(LEASES)
    private val log: MongoCollection<Document> = database.getCollection<Document>(LOG)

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

    suspend fun startRun(runId: String, filter: EnrichmentFilter, sources: Set<EnrichmentSource>, stage: EnrichmentStage) {
        runs.insertOne(
            Document("_id", runId)
                .append("startedAt", Date(clock()))
                .append("status", RUN_RUNNING)
                .append(
                    "filter",
                    Document("missing", filter.missing.map { it.key })
                        .append("present", filter.present.map { it.key })
                        .append("source", filter.source.key)
                        .append("every", filter.every),
                )
                .append("stage", stage.key)
                .append("sources", sources.map { it.key })
                .append("cursor", null)
                .append("counts", Document()),
        )
    }

    suspend fun findRun(runId: String): StoredRun? = runs.find(Filters.eq("_id", runId)).firstOrNull()?.let { doc ->
        val filter = doc.get("filter", Document::class.java)
        StoredRun(
            id = runId,
            filter = EnrichmentFilter(
                missing = filter.fields("missing"),
                present = filter.fields("present"),
                source = QueueSource.fromKey(filter.getString("source").orEmpty()) ?: QueueSource.ALL,
                every = filter.getInteger("every"),
            ),
            sources = doc.getList("sources", String::class.java).orEmpty().mapNotNull(EnrichmentSource::fromKey).toSet(),
            cursor = doc.getString("cursor"),
            counts = doc.get("counts", Document::class.java).orEmpty().mapValues { (it.value as? Number)?.toLong() ?: 0L },
            status = doc.getString("status"),
            startedAt = doc.getDate("startedAt"),
            // Runs stored before the AI stage existed have no stage: they are catalog runs.
            stage = doc.getString("stage")?.let(EnrichmentStage::fromKey) ?: EnrichmentStage.CATALOG,
        )
    }

    private fun Document.fields(name: String): Set<MissingField> =
        getList(name, String::class.java).orEmpty().mapNotNull(MissingField::fromKey).toSet()

    suspend fun markRunning(runId: String) {
        runs.updateOne(Filters.eq("_id", runId), Updates.set("status", RUN_RUNNING))
    }

    suspend fun saveProgress(runId: String, cursor: String?, counts: EnrichmentCounts) {
        runs.updateOne(
            Filters.eq("_id", runId),
            Updates.combine(Updates.set("cursor", cursor), Updates.set("counts", Document(counts.toMap()))),
        )
    }

    suspend fun finishRun(runId: String, status: String, reason: StopReason?) {
        runs.updateOne(
            Filters.eq("_id", runId),
            Updates.combine(
                Updates.set("status", status),
                Updates.set("stopReason", reason?.name),
                Updates.set("finishedAt", Date(clock())),
            ),
        )
    }

    /** Written before the record is changed, so a crash never leaves a change without its snapshot. */
    suspend fun recordPending(entry: LogEntry) {
        log.replaceOne(
            Filters.and(Filters.eq("runId", entry.runId), Filters.eq("bookId", entry.bookId)),
            Document("runId", entry.runId)
                .append("bookId", entry.bookId)
                .append("failureId", entry.failureId)
                .append("status", LOG_PENDING)
                .append("outcome", if (entry.complete) "COMPLETE" else "PARTIAL")
                .append(
                    "fields",
                    entry.fields.map { Document("field", it.field.key).append("origin", it.origin).append("source", it.source) },
                )
                .append("before", Document("record", entry.before.record).append("failure", entry.before.failure))
                .append("isbn", entry.isbn)
                .append("isbnStoredBefore", entry.isbnStoredBefore)
                .append("at", Date(clock())),
            ReplaceOptions().upsert(true),
        )
    }

    suspend fun markApplied(runId: String, bookId: String, savedAsValid: Boolean) {
        log.updateOne(
            Filters.and(Filters.eq("runId", runId), Filters.eq("bookId", bookId)),
            Updates.combine(Updates.set("status", LOG_APPLIED), Updates.set("savedAsValid", savedAsValid)),
        )
    }

    suspend fun entriesOf(runId: String): List<Document> = log.find(Filters.eq("runId", runId)).toList()

    suspend fun markEntryUndone(runId: String, bookId: String) {
        log.updateOne(
            Filters.and(Filters.eq("runId", runId), Filters.eq("bookId", bookId)),
            Updates.set("status", LOG_UNDONE),
        )
    }
}
