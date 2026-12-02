package org.opira.bookapi.maintenance.enrichment

import java.util.zip.CRC32
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.MissingField

/** Which records of the queue are taken, by where they were collected. */
internal enum class QueueSource(val key: String) {
    ALL("all"),
    API("api"),
    SCRAP("scrap");

    fun toFilter(): BookSourceFilter = when (this) {
        ALL -> BookSourceFilter.All
        API -> BookSourceFilter.ApiOnly
        SCRAP -> BookSourceFilter.ScrapedOnly
    }

    companion object {
        fun fromKey(key: String): QueueSource? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/**
 * The work queue is the erroneous list as the triage screens filter it: a record must lack all of [missing], and must
 * not lack any of [present].
 *
 * @property every when set, only about one record in [every] is taken. The choice depends on the record's failure id
 * alone (a checksum of it), so it is spread evenly over the whole queue, does not depend on where a run stopped, and is
 * the same when a run is resumed. It makes a small `--limit` a representative sample of a queue that is ordered by age.
 */
internal data class EnrichmentFilter(
    val missing: Set<MissingField> = emptySet(),
    val present: Set<MissingField> = emptySet(),
    val source: QueueSource = QueueSource.ALL,
    val every: Int? = null,
) {
    fun takes(failureId: String): Boolean =
        every == null || every <= 1 || CRC32().apply { update(failureId.toByteArray()) }.value % every == 0L
}

/**
 * Which kind of value the job looks for. [CATALOG] takes values from catalog records that match the book (the default).
 * [AI] asks a language model for a description, and only for records whose description is their only gap; it is opt-in.
 */
internal enum class EnrichmentStage(val key: String) {
    CATALOG("catalog"),
    AI("ai");

    companion object {
        fun fromKey(key: String): EnrichmentStage? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/**
 * A catalog the job may take values from. Google Books is deliberately absent: its API terms limit storing its
 * content, so the job does not use it without Google's permission.
 */
internal enum class EnrichmentSource(val key: String) {
    CATALOG("catalog"),
    OPEN_LIBRARY("openlibrary");

    companion object {
        fun fromKey(key: String): EnrichmentSource? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/**
 * What one invocation of the job does.
 *
 * @property stage the kind of value looked for; [sources] only matter for the catalog stage.
 * @property apply false for a dry run: sources are asked and a report is written, nothing in the database changes.
 * @property limit at most this many records are looked at in this invocation.
 * @property budget at most this many records that need a catalog lookup are asked in this invocation.
 * @property resumeRunId continue this stopped run (its filter, sources, cursor and counts) instead of starting one.
 * @property sampleSize how many proposals are written to the review file.
 */
internal data class EnrichmentOptions(
    val filter: EnrichmentFilter = EnrichmentFilter(),
    val sources: Set<EnrichmentSource> = setOf(EnrichmentSource.CATALOG),
    val stage: EnrichmentStage = EnrichmentStage.CATALOG,
    val apply: Boolean = false,
    val limit: Int? = null,
    val budget: Int? = null,
    val resumeRunId: String? = null,
    val sampleSize: Int = DEFAULT_SAMPLE_SIZE,
) {
    companion object {
        const val DEFAULT_SAMPLE_SIZE = 50
    }
}

/** Why an invocation stopped. */
internal enum class StopReason {
    /** Every record of the queue was looked at. */
    QUEUE_EMPTY,

    /** `--limit` was reached. */
    LIMIT,

    /** `--daily-budget` was reached. */
    BUDGET,

    /** A source answered "too many requests" twice in a row. Resume later. */
    RATE_LIMITED,

    /** Another run took the lease: this one stopped without touching the record in hand. */
    LEASE_LOST,

    /** Several records in a row could not be written: the database is probably unavailable. */
    ERRORS,
}

/** A named counter set that survives a stop: it is stored on the run and continued by `--resume`. */
internal class EnrichmentCounts(initial: Map<String, Long> = emptyMap()) {
    private val values = initial.toMutableMap()

    fun increment(key: String) {
        values[key] = (values[key] ?: 0L) + 1
    }

    operator fun get(key: String): Long = values[key] ?: 0L

    fun toMap(): Map<String, Long> = values.toSortedMap()

    companion object {
        const val PROCESSED = "processed"
        const val LOOKED_UP = "lookedUp"
        const val COMPLETE = "complete"
        const val PARTIAL = "partial"
        const val UNTOUCHED_PREFIX = "untouched."
        const val REJECTED_PREFIX = "rejected."
        const val SAVED_AS_VALID = "savedAsValid"
        const val STILL_INVALID = "stillInvalid"
        const val COMPLETE_BUT_INVALID = "completeButInvalid"
        const val REGISTRATION_ERRORS = "registrationErrors"
        const val WRITE_ERRORS = "writeErrors"
        const val NOT_SAMPLED = "notSampled"
    }
}

/** What an invocation did, as text for the owner. It never carries record contents. */
internal data class EnrichmentReport(
    val dryRun: Boolean,
    val runId: String?,
    val stopReason: StopReason?,
    val refusal: String?,
    val counts: Map<String, Long>,
    val samplePath: String?,
    val sources: Set<EnrichmentSource>,
    val stage: EnrichmentStage = EnrichmentStage.CATALOG,
    val model: String? = null,
) {
    fun toText(): String = buildString {
        appendLine("Bulk enrichment (${if (dryRun) "dry run" else "APPLIED"})")
        if (refusal != null) {
            appendLine("REFUSED: $refusal")
            return@buildString
        }
        runId?.let { appendLine("Run id: $it") }
        if (stage == EnrichmentStage.AI) {
            appendLine("Stage: ai (model ${model ?: "unknown"})")
        } else {
            appendLine("Sources: ${sources.joinToString { it.key }}")
        }
        appendLine("Stopped because: ${stopReason?.name ?: "unknown"}")
        counts.forEach { (key, value) -> appendLine("  $key: $value") }
        samplePath?.let { appendLine("Proposals to review: $it") }
    }
}
