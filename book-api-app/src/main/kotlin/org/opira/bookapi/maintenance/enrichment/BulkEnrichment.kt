package org.opira.bookapi.maintenance.enrichment

import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.EnrichmentSkipReason
import org.opira.book.domain.model.book.model.toBookToFix
import org.opira.bookapi.application.adapters.outbound.persistence.EnrichmentBatch
import org.opira.bookapi.application.adapters.outbound.persistence.EnrichmentCandidate
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.COMPLETE
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.COMPLETE_BUT_INVALID
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.LOOKED_UP
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.NOT_SAMPLED
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.PARTIAL
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.PROCESSED
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.REGISTRATION_ERRORS
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.SAVED_AS_VALID
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.STILL_INVALID
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.REJECTED_PREFIX
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.UNTOUCHED_PREFIX
import org.opira.bookapi.maintenance.enrichment.EnrichmentCounts.Companion.WRITE_ERRORS
import org.slf4j.LoggerFactory

private const val DEFAULT_BATCH_SIZE = 50
private const val MAX_CONSECUTIVE_ERRORS = 5

/**
 * Timings of the job.
 *
 * @property leaseTtl how long a lease stays valid without a heartbeat; a crashed run frees the queue after this.
 * @property heartbeat how often the running job extends its lease (well under [leaseTtl]).
 * @property rateLimitBackoff how long to wait after a "too many requests" answer before asking once more.
 */
internal data class EnrichmentSettings(
    val batchSize: Int = DEFAULT_BATCH_SIZE,
    val leaseTtl: Duration = 2.minutes,
    val heartbeat: Duration = 30.seconds,
    val rateLimitBackoff: Duration = 30.seconds,
)

/**
 * What the job does with one record and how it notices that a source is rate limiting it: [decide] is the catalog
 * decision or the AI description decision, and [breaker] remembers a "too many requests" answer given while deciding.
 * [model] names the language model of the AI stage (shown in the report).
 */
internal data class StageAccess(
    val stage: EnrichmentStage,
    val decide: suspend (BookToFix) -> EnrichmentDecision,
    val breaker: RateLimitBreaker,
    val model: String? = null,
)

/** Where the job writes its review file, who it says it is when taking the lease, and its source of randomness. */
internal data class EnrichmentEnvironment(val sampleDirectory: Path, val owner: String, val random: Random = Random.Default)

/** The state of one invocation: where it is in the queue and what it has done. */
private data class RunState(
    val runId: String?,
    val filter: EnrichmentFilter,
    val options: EnrichmentOptions,
    var cursor: String?,
    val counts: EnrichmentCounts,
    val sample: ProposalSample,
    val leaseLost: AtomicBoolean,
) {
    var lookupsThisInvocation = 0
    var examinedThisInvocation = 0
    var consecutiveErrors = 0
}

/**
 * The bulk enrichment of erroneous records:
 * walks the erroneous list in the order of the triage screens, decides for each record what catalogs can add (no
 * language model), and, when applying, writes it through [applier].
 *
 * - **Dry run (default)**: asks the sources and reports; nothing is written, no lease is taken.
 * - **Apply**: takes the lease (one run at a time, across pods), stores its progress after every batch so a stopped run
 *   continues where it stopped, and logs every record it changes so the run can be undone.
 *
 * It logs counts and ids only: never record contents.
 */
internal class BulkEnrichment(
    private val queue: suspend (EnrichmentFilter, String?, Int) -> EnrichmentBatch,
    private val stageAccess: StageAccess,
    private val store: EnrichmentStore,
    private val applier: EnrichmentApplier,
    private val environment: EnrichmentEnvironment,
    private val settings: EnrichmentSettings = EnrichmentSettings(),
) {
    private val logger = LoggerFactory.getLogger(BulkEnrichment::class.java)

    suspend fun run(options: EnrichmentOptions): EnrichmentReport {
        val resumeId = options.resumeRunId
        val resumed = resumeId?.let { store.findRun(it) }
        return when {
            resumeId != null && !options.apply -> refused(options, "--resume needs --apply.")
            resumeId != null && resumed == null -> refused(options, "There is no run with this id.")
            resumed?.status == RUN_UNDONE -> refused(options, "This run was undone; start a new one.")
            resumed != null && resumed.stage != options.stage ->
                refused(options, "This run was started with the ${resumed.stage.key} stage: pass --stage=${resumed.stage.key}.")
            options.apply -> applyRun(options, resumed)
            else -> scan(options)
        }
    }

    private fun refused(options: EnrichmentOptions, reason: String) = EnrichmentReport(
        dryRun = !options.apply,
        runId = options.resumeRunId,
        stopReason = null,
        refusal = reason,
        counts = emptyMap(),
        samplePath = null,
        sources = options.sources,
        stage = options.stage,
        model = stageAccess.model,
    )

    private suspend fun scan(options: EnrichmentOptions): EnrichmentReport {
        val state = newState(null, options.filter, options, null, EnrichmentCounts(), AtomicBoolean(false))
        val reason = loop(state)
        return report(state, options.sources, reason, "dry-run-${System.currentTimeMillis()}")
    }

    private suspend fun applyRun(options: EnrichmentOptions, resumed: StoredRun?): EnrichmentReport {
        val runId = resumed?.id ?: UUID.randomUUID().toString()
        val sources = resumed?.sources ?: options.sources
        if (!store.tryAcquireLease(runId, environment.owner, settings.leaseTtl)) {
            return refused(options, "Another run holds the lease. Wait for it to finish or for its lease to expire.")
        }
        try {
            if (resumed == null) store.startRun(runId, options.filter, sources, options.stage) else store.markRunning(runId)
            val state = newState(
                runId = runId,
                filter = resumed?.filter ?: options.filter,
                options = options,
                cursor = resumed?.cursor,
                counts = EnrichmentCounts(resumed?.counts.orEmpty()),
                leaseLost = AtomicBoolean(false),
            )
            val reason = coroutineScope {
                val heartbeat = launch { keepLease(runId, state.leaseLost) }
                try {
                    loop(state)
                } finally {
                    heartbeat.cancel()
                }
            }
            store.saveProgress(runId, state.cursor, state.counts)
            store.finishRun(runId, if (reason == StopReason.QUEUE_EMPTY) RUN_DONE else RUN_STOPPED, reason)
            logger.info("Run {} stopped: {} {}", runId, reason, state.counts.toMap())
            return report(state, sources, reason, "sample-$runId")
        } finally {
            withContext(NonCancellable) { store.releaseLease(runId) }
        }
    }

    private fun newState(
        runId: String?,
        filter: EnrichmentFilter,
        options: EnrichmentOptions,
        cursor: String?,
        counts: EnrichmentCounts,
        leaseLost: AtomicBoolean,
    ) = RunState(runId, filter, options, cursor, counts, ProposalSample(options.sampleSize, environment.random), leaseLost)

    private fun report(state: RunState, sources: Set<EnrichmentSource>, reason: StopReason, sampleName: String) =
        EnrichmentReport(
            dryRun = state.runId == null,
            runId = state.runId,
            stopReason = reason,
            refusal = null,
            counts = state.counts.toMap(),
            samplePath = state.sample.writeTo(environment.sampleDirectory, sampleName)?.toString(),
            sources = sources,
            stage = state.options.stage,
            model = stageAccess.model,
        )

    /** Extends the lease until cancelled. A failed extension is retried at the next beat; a lost lease is flagged. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun keepLease(runId: String, lost: AtomicBoolean) {
        while (!lost.get()) {
            delay(settings.heartbeat)
            try {
                if (!store.renewLease(runId, settings.leaseTtl)) lost.set(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Lease renewal failed ({}); retrying at the next beat", e::class.simpleName)
            }
        }
    }

    private suspend fun loop(state: RunState): StopReason {
        while (true) {
            val batch = queue(state.filter, state.cursor, settings.batchSize)
            val last = batch.lastFailureId ?: return StopReason.QUEUE_EMPTY
            for (candidate in batch.candidates) {
                val stop = visit(state, candidate)
                if (stop != null) return stop
                state.cursor = candidate.failureId
            }
            state.cursor = last
            state.runId?.let { store.saveProgress(it, state.cursor, state.counts) }
        }
    }

    /** Takes the next record of the queue if the sampling keeps it. A non-null result stops the run before it. */
    private suspend fun visit(state: RunState, candidate: EnrichmentCandidate): StopReason? {
        if (!state.filter.takes(candidate.failureId)) {
            state.counts.increment(NOT_SAMPLED)
            return null
        }
        return stopBefore(state) ?: handle(state, candidate)
    }

    private fun stopBefore(state: RunState): StopReason? = when {
        state.leaseLost.get() -> StopReason.LEASE_LOST
        state.options.limit?.let { state.examinedThisInvocation >= it } == true -> StopReason.LIMIT
        state.options.budget?.let { state.lookupsThisInvocation >= it } == true -> StopReason.BUDGET
        else -> null
    }

    /** Handles one record. A non-null result stops the run before the record counts as done. */
    private suspend fun handle(state: RunState, candidate: EnrichmentCandidate): StopReason? {
        val book = candidate.item.toBookToFix()
        val decision = decideWithBackoff(book) ?: return StopReason.RATE_LIMITED
        state.examinedThisInvocation++
        state.counts.increment(PROCESSED)
        if (decision.usedSources()) {
            state.lookupsThisInvocation++
            state.counts.increment(LOOKED_UP)
        }
        return when (decision) {
            is EnrichmentDecision.Untouched -> {
                state.counts.increment(UNTOUCHED_PREFIX + decision.reason.name)
                decision.rejections.forEach { state.counts.increment(REJECTED_PREFIX + it.name) }
                null
            }
            is EnrichmentDecision.Complete -> commit(state, candidate, book, Change(decision.book, decision.filled, true))
            is EnrichmentDecision.Partial -> commit(state, candidate, book, Change(decision.book, decision.filled, false))
        }
    }

    private fun EnrichmentDecision.usedSources(): Boolean =
        !(this is EnrichmentDecision.Untouched && reason in SKIPPED_WITHOUT_LOOKUP)

    /** Asks the sources; after a "too many requests" answer waits once and asks again. `null`: still limited. */
    private suspend fun decideWithBackoff(book: BookToFix): EnrichmentDecision? {
        val first = stageAccess.decide(book)
        if (stageAccess.breaker.takeTrip() == null) return first
        delay(settings.rateLimitBackoff)
        val second = stageAccess.decide(book)
        return if (stageAccess.breaker.takeTrip() == null) second else null
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun commit(
        state: RunState,
        candidate: EnrichmentCandidate,
        before: BookToFix,
        change: Change,
    ): StopReason? {
        state.counts.increment(if (change.complete) COMPLETE else PARTIAL)
        state.sample.offer { proposalDocument(before, change) }
        val runId = state.runId ?: return null
        return try {
            tally(state, change, applier.apply(runId, candidate, change))
            if (state.consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) StopReason.ERRORS else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Could not write record {} ({})", candidate.item.id, e::class.simpleName)
            state.counts.increment(WRITE_ERRORS)
            if (++state.consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) StopReason.ERRORS else null
        }
    }

    private fun tally(state: RunState, change: Change, result: ApplyResult) {
        when (result) {
            ApplyResult.SAVED_AS_VALID -> {
                state.counts.increment(SAVED_AS_VALID)
                state.consecutiveErrors = 0
            }
            ApplyResult.STILL_INVALID -> {
                state.counts.increment(STILL_INVALID)
                if (change.complete) state.counts.increment(COMPLETE_BUT_INVALID)
                state.consecutiveErrors = 0
            }
            ApplyResult.REGISTRATION_ERROR -> {
                state.counts.increment(REGISTRATION_ERRORS)
                state.consecutiveErrors++
            }
        }
    }

    private companion object {
        val SKIPPED_WITHOUT_LOOKUP = setOf(
            EnrichmentSkipReason.NOTHING_MISSING,
            EnrichmentSkipReason.INSUFFICIENT_DATA,
            EnrichmentSkipReason.NOT_DESCRIPTION_ONLY,
        )

    }
}
