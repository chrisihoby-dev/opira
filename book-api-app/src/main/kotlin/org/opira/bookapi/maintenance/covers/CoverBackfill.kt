package org.opira.bookapi.maintenance.covers

import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.opira.book.application.usecase.collection.CoverCopies
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.isStoredCoverPath
import org.slf4j.LoggerFactory

private const val DEFAULT_BATCH_SIZE = 20
private const val DEFAULT_FAILED_BATCHES = 2

/** The counts a report and a stored run carry. */
internal object CoverCounts {
    const val EXAMINED = "examined"
    const val REUSED = "reused"
    const val DOWNLOADED = "downloaded"
    const val FAILED = "failed"
    const val WRITTEN = "written"
    const val CHANGED_MEANWHILE = "changedMeanwhile"
    const val WOULD_REUSE = "wouldReuse"
    const val WOULD_DOWNLOAD = "wouldDownload"
    const val PUT_BACK = "putBack"
    const val CHANGED_SINCE = "changedSince"
}

/** Why a run stopped. Only [QUEUE_EMPTY] finishes it; after the others it can be resumed. */
internal enum class CoverStopReason { QUEUE_EMPTY, LIMIT, SOURCE_PAUSED, COPIES_FAILING, LEASE_LOST }

/**
 * Timings and bounds of the job. A batch is at most [batchSize] covers, copied a few at a time with a timeout each, so
 * it ends well inside [leaseTtl]; the lease is renewed after every batch. After [failedBatches] batches in a row where
 * every copy failed (storage down, the source gone), the run stops.
 */
internal data class CoverBackfillSettings(
    val batchSize: Int = DEFAULT_BATCH_SIZE,
    val leaseTtl: Duration = 5.minutes,
    val failedBatches: Int = DEFAULT_FAILED_BATCHES,
)

/**
 * What the job copies with: [copiesOf] the domain's rule (reuse a copy made before, otherwise copy each link once),
 * [findCopies] the lookup of copies made before (the only thing a dry run asks), [isPausedFor] whether a source asked
 * the archiver to stop, and [switchedOn] the sources the operator switched on in `COVER_COPY_SOURCES`.
 */
internal data class CoverCopying(
    val copiesOf: suspend (Set<String>) -> CoverCopies,
    val findCopies: suspend (Set<String>) -> Map<String, String>,
    val isPausedFor: (String) -> Boolean,
    val switchedOn: Set<CoverSource>,
)

/** What an invocation did, as counts and ids only. */
internal data class CoverBackfillReport(
    val dryRun: Boolean,
    val source: CoverSource?,
    val runId: String?,
    val refusal: String? = null,
    val stopReason: CoverStopReason? = null,
    val counts: Map<String, Long> = emptyMap(),
    val linkedBooks: Long? = null,
    val undo: Boolean = false,
) {
    fun toText(): String = refusal?.let { "Cover copy REFUSED: $it" } ?: buildString {
        if (undo) {
            append("Undo of cover copy run $runId (${source?.settingName}): covers put back")
        } else {
            append("Cover copy of ${source?.settingName} (${if (dryRun) "dry run: nothing written, nothing downloaded" else "APPLY"})")
            runId?.let { append(", run $it") }
            stopReason?.let { append(", stopped: $it") }
            linkedBooks?.let { append("\n  books linking their cover to ${source?.host}: $it") }
        }
        counts.forEach { (name, count) -> append("\n  $name: $count") }
        // A stopped copy run (not an undo, not a dry run, which have no stop reason) can be continued or put back.
        if (!undo && stopReason != null && stopReason != CoverStopReason.QUEUE_EMPTY) {
            append("\n  continue with --resume=$runId --apply; put it back with --undo=$runId")
        }
    }
}

/**
 * The cover backfill of valid books (`books` only; collected records are copied when they are integrated).
 *
 * - **Dry run (default)**: reads the books of one source and counts which covers a copy made before would serve and
 *   which would be downloaded. Nothing is downloaded or written, no lease is taken.
 * - **Apply**: refused unless the source is switched on in `COVER_COPY_SOURCES`. Takes the lease (one run at a time,
 *   across pods), copies each batch through the domain's rule, logs each book before changing it, changes `cover` and
 *   `originalCover` only while the cover is still the link it read, and stores its progress after every batch so a
 *   stopped run continues where it stopped. It stops at the limit, when the source asks to stop (403, 429 or 503), when
 *   copies keep failing, or when it loses the lease.
 *
 * It logs counts and ids only.
 */
internal class CoverBackfill(
    private val books: CoverBackfillBooks,
    private val store: CoverBackfillStore,
    private val copying: CoverCopying,
    private val owner: String,
    private val settings: CoverBackfillSettings = CoverBackfillSettings(),
) {
    private val logger = LoggerFactory.getLogger(CoverBackfill::class.java)

    suspend fun run(command: CoverBackfillCommand.Copy): CoverBackfillReport {
        val resumed = command.resumeRunId?.let { store.findRun(it) }
        val source = resumed?.source ?: command.source
        val refusal = refusalOf(command, resumed, source)
        return when {
            refusal != null || source == null -> CoverBackfillReport(!command.apply, source, command.resumeRunId, refusal)
            command.apply -> apply(source, command.limit, resumed)
            else -> dryRun(source, command.limit)
        }
    }

    /** Why [command] is not run, or null. Applying needs the source switched on: copying is the operator's choice. */
    private fun refusalOf(command: CoverBackfillCommand.Copy, resumed: CoverRun?, source: CoverSource?): String? = when {
        command.resumeRunId != null && resumed == null -> "There is no run with this id."
        resumed?.status == COVER_RUN_UNDONE -> "This run was undone; start a new one."
        resumed?.status == COVER_RUN_DONE -> "This run has finished: every book of its source was looked at."
        source == null -> "Name the source to copy: --source=NAME."
        command.apply && source !in copying.switchedOn ->
            "${source.settingName} is not switched on in COVER_COPY_SOURCES. Copying a source's covers is the " +
                "operator's choice: read its terms (${source.termsUrl}) first."
        else -> null
    }

    private suspend fun dryRun(source: CoverSource, limit: Int): CoverBackfillReport {
        val counts = mutableMapOf(CoverCounts.EXAMINED to 0L, CoverCounts.WOULD_REUSE to 0L, CoverCounts.WOULD_DOWNLOAD to 0L)
        var cursor: String? = null
        while (counts.getValue(CoverCounts.EXAMINED) < limit) {
            val left = (limit - counts.getValue(CoverCounts.EXAMINED)).toInt()
            val batch = books.nextBatch(source, cursor, minOf(settings.batchSize, left))
            cursor = batch.lastId ?: break
            val links = batch.candidates.mapTo(mutableSetOf()) { it.link }
            val known = copying.findCopies(links).filter { (link, path) -> link in links && path.isStoredCoverPath() }
            val reusable = batch.candidates.count { it.link in known }
            counts.add(CoverCounts.EXAMINED, batch.candidates.size)
            counts.add(CoverCounts.WOULD_REUSE, reusable)
            counts.add(CoverCounts.WOULD_DOWNLOAD, batch.candidates.size - reusable)
        }
        return CoverBackfillReport(dryRun = true, source, runId = null, counts = counts, linkedBooks = books.countLinks(source))
    }

    private suspend fun apply(source: CoverSource, limit: Int, resumed: CoverRun?): CoverBackfillReport {
        val runId = resumed?.id ?: UUID.randomUUID().toString()
        if (!store.tryAcquireLease(runId, owner, settings.leaseTtl)) {
            return CoverBackfillReport(
                dryRun = false, source, runId,
                refusal = "Another run holds the lease. Wait for it to finish or for its lease to expire.",
            )
        }
        val state = ApplyState(runId, source, resumed?.cursor, resumed?.counts.orEmpty().toMutableMap())
        // Null after an unexpected error: the run is then stored as stopped by a failure, and can be resumed.
        var reason: CoverStopReason? = null
        try {
            if (resumed == null) store.startRun(runId, source) else store.markRunning(runId)
            logger.info("Cover copy run {} of {} started (limit {})", runId, source.settingName, limit)
            reason = copyBatches(state, limit)
        } finally {
            withContext(NonCancellable) {
                val status = if (reason == CoverStopReason.QUEUE_EMPTY) COVER_RUN_DONE else COVER_RUN_STOPPED
                store.finishRun(runId, status, reason?.name ?: "FAILED")
                store.releaseLease(runId)
                logger.info("Cover copy run {} {}: {}, counts {}", runId, status, reason, state.counts)
            }
        }
        return CoverBackfillReport(dryRun = false, source, runId, stopReason = reason, counts = state.counts)
    }

    /** The state of one applying invocation. Counts carry over from the stored run when it is resumed. */
    private class ApplyState(val runId: String, val source: CoverSource, var cursor: String?, val counts: MutableMap<String, Long>) {
        var examinedNow = 0
        var failedBatchesInARow = 0
    }

    private suspend fun copyBatches(state: ApplyState, limit: Int): CoverStopReason {
        while (state.examinedNow < limit) {
            val batch = books.nextBatch(state.source, state.cursor, minOf(settings.batchSize, limit - state.examinedNow))
            val lastId = batch.lastId ?: return CoverStopReason.QUEUE_EMPTY
            val copies = copying.copiesOf(batch.candidates.mapTo(mutableSetOf()) { it.link })
            batch.candidates.forEach { candidate -> write(state, candidate, copies) }
            state.cursor = lastId
            state.examinedNow += batch.candidates.size
            state.counts.add(CoverCounts.EXAMINED, batch.candidates.size)
            store.saveProgress(state.runId, state.cursor, state.counts)
            state.failedBatchesInARow = if (batch.candidates.isNotEmpty() && copies.paths.isEmpty()) state.failedBatchesInARow + 1 else 0
            val stop = when {
                batch.candidates.any { copying.isPausedFor(it.link) } -> CoverStopReason.SOURCE_PAUSED
                state.failedBatchesInARow >= settings.failedBatches -> CoverStopReason.COPIES_FAILING
                !store.renewLease(state.runId, settings.leaseTtl) -> CoverStopReason.LEASE_LOST
                else -> null
            }
            if (stop != null) return stop
        }
        return CoverStopReason.LIMIT
    }

    private suspend fun write(state: ApplyState, candidate: CoverCandidate, copies: CoverCopies) {
        val path = copies.paths[candidate.link]
        if (path == null) {
            state.counts.add(CoverCounts.FAILED, 1)
            return
        }
        state.counts.add(if (candidate.link in copies.reused) CoverCounts.REUSED else CoverCounts.DOWNLOADED, 1)
        store.recordPending(CoverLogEntry(state.runId, candidate.bookId, candidate.link, path, candidate.originalCover))
        val written = books.swapToCopy(candidate.bookId, candidate.link, path)
        store.markEntry(state.runId, candidate.bookId, if (written) COVER_LOG_APPLIED else COVER_LOG_SKIPPED)
        state.counts.add(if (written) CoverCounts.WRITTEN else CoverCounts.CHANGED_MEANWHILE, 1)
    }
}

/**
 * Puts back the covers a run changed: each book still showing the run's copy gets the source's link as its cover again
 * and its original cover as it was. A book changed since (an admin's edit) is left as it is and counted. The copies
 * stay in the storage: they are named by their content and may serve other books.
 */
internal class CoverBackfillUndo(
    private val books: CoverBackfillBooks,
    private val store: CoverBackfillStore,
    private val owner: String,
    private val leaseTtl: Duration = CoverBackfillSettings().leaseTtl,
) {
    suspend fun undo(runId: String): CoverBackfillReport {
        val run = store.findRun(runId)
        val refusal = when {
            run == null -> "There is no run with this id."
            run.status == COVER_RUN_UNDONE -> "This run was already undone."
            !store.tryAcquireLease(runId, owner, leaseTtl) ->
                "Another run holds the lease. Wait for it to finish or for its lease to expire."
            else -> null
        }
        if (refusal != null || run == null) return CoverBackfillReport(dryRun = false, run?.source, runId, refusal)
        val counts = mutableMapOf(CoverCounts.PUT_BACK to 0L, CoverCounts.CHANGED_SINCE to 0L)
        try {
            store.appliedEntries(runId).forEach { entry ->
                val putBack = books.swapBack(entry)
                if (putBack) store.markEntry(runId, entry.bookId, COVER_LOG_UNDONE)
                counts.add(if (putBack) CoverCounts.PUT_BACK else CoverCounts.CHANGED_SINCE, 1)
            }
            store.finishRun(runId, COVER_RUN_UNDONE, null)
        } finally {
            withContext(NonCancellable) { store.releaseLease(runId) }
        }
        return CoverBackfillReport(dryRun = false, run.source, runId, counts = counts, undo = true)
    }
}

private fun MutableMap<String, Long>.add(name: String, count: Int) {
    this[name] = (this[name] ?: 0L) + count
}
