package org.opira.book.application.usecase.collection.session

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseAcquirer
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseReleaser
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRenewer
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.usecase.utils.logCompletion
import org.opira.book.application.usecase.utils.recordRuntimeSafely
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.toPauseMessage
import kotlin.math.absoluteValue
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionConfigUpdater

private val logger = Logger.withTag("SessionWorker")

/** How long a lease holds without a renewal: the session of a worker that died is free after this time. */
private const val LEASE_DURATION_MS = 30_000L

/** How often a worker looks whether its session was paused: a pause stops it within this time. */
private const val PAUSE_CHECK_MS = 1_000L

/** The lease is renewed once every this many pause checks, so it survives two renewals that fail. */
private const val PAUSE_CHECKS_PER_RENEWAL = 10

private const val LEASE_RETRY_MS = 500L

/** Tries of a resume before it gives up: 35 seconds, a little more than the lease of a worker that died. */
private const val LEASE_TRIES = 70

private const val STILL_RUNNING_REASON =
    "The session was not resumed: its previous run has not stopped yet. Try again in a moment."

internal fun newWorkerId(): String = "worker-${Random.nextLong().absoluteValue}"

/** Takes the lease of a session that no worker has run yet. */
context(leases: SessionLeaseAcquirer)
internal suspend fun acquireSession(sessionId: String, workerId: String): Boolean =
    leases.acquireLease(sessionId, workerId, LEASE_DURATION_MS)

/**
 * Whether [workerId] still owns the session, which renews its lease. A worker asks before it takes work from the queue:
 * one that was cut off for longer than its lease may have been replaced.
 */
context(leases: SessionLeaseRenewer)
internal suspend fun stillOwnsSession(sessionId: String, workerId: String): Boolean =
    leases.renewLease(sessionId, workerId, LEASE_DURATION_MS)

/**
 * Takes the lease of a paused session for [workerId]. The worker that ran the session keeps its lease until it has
 * stopped, so this waits for it: two workers never run one session. The lease of a worker that died expires.
 *
 * @return `false` if the session is not paused (any more), or if its lease stayed taken; the session then says so.
 */
context(sessions: CollectionSessionProvider, leases: SessionLeaseAcquirer, pauser: CollectionSessionPauseCasUpdater)
internal suspend fun acquirePausedSession(sessionId: String, workerId: String): Boolean {
    repeat(LEASE_TRIES) {
        val status = sessions.getSession(sessionId)?.status
        if (status != PAUSED) {
            logger.w { "Session $sessionId is ${status ?: "gone"}, not PAUSED. Not resuming it." }
            return false
        }
        if (acquireSession(sessionId, workerId)) return true
        delay(LEASE_RETRY_MS.milliseconds)
    }
    logger.w { "The lease of session $sessionId is still taken. Not resuming it." }
    pauser.compareAndPause(sessionId, expectedAnyOf = setOf(PAUSED), pauseReason = STILL_RUNNING_REASON)
    return false
}

/**
 * Gives a session that its worker has just taken up the pace its resume asked for. What is `null` keeps its stored value.
 * Only that worker does it, once the session has left PAUSED: a resume that comes too late changes nothing.
 */
context(config: CollectionSessionConfigUpdater)
internal suspend fun applyAskedPace(sessionId: String, concurrency: Int?, delayMs: Long?) {
    if (concurrency != null || delayMs != null) config.updateSessionConfig(sessionId, concurrency, delayMs)
}

/**
 * Runs a session whose lease [workerId] has just taken. [begin] moves it to its running status and returns what [work]
 * needs, or `null` if there is nothing to run. While [work] runs, the lease is renewed, and [work] is cancelled when the
 * session is paused or the lease is lost. The lease is given back on every way out.
 *
 * An error that [begin] or [work] leaves unhandled is logged and handed to [pause] with a reason, while the lease is still
 * held: the session never looks active with nobody running it.
 */
context(
    sessions: CollectionSessionProvider,
    renewer: SessionLeaseRenewer,
    releaser: SessionLeaseReleaser,
    recordRuntime: SessionRuntimeRecorder
)
internal suspend fun <S : Any> runLeasedSession(
    sessionId: String,
    workerId: String,
    pause: suspend (reason: String) -> Unit,
    begin: suspend () -> S?,
    work: suspend CoroutineScope.(S) -> Unit,
) {
    val startInstant = now()
    try {
        catch({
            val started = begin()
            if (started != null) {
                coroutineScope {
                    val watchdog = launch { watchSession(sessionId, workerId, running = this@coroutineScope) }
                    launch { recordRuntimeSafely(sessionId, recordRuntime) }
                    try {
                        coroutineScope { work(started) }
                    } finally {
                        watchdog.cancel()
                    }
                }
                logCompletion(startInstant, sessionId, cause = null)
            }
        }) { error ->
            logCompletion(startInstant, sessionId, cause = error)
            catch({ pause(error.toPauseMessage("The collection stopped on an error")) }) { pauseError ->
                logger.e(pauseError) { "Session $sessionId could not be paused either. Its recovery will pause it." }
            }
        }
    } finally {
        // Also when this coroutine itself is cancelled (a shutdown): the next worker then does not wait for the expiry.
        withContext(NonCancellable) { releaser.releaseLease(sessionId, workerId) }
    }
}

/** Renews the lease, and cancels [running] once the session is paused or the lease is lost. */
context(sessions: CollectionSessionProvider, leases: SessionLeaseRenewer)
private suspend fun watchSession(sessionId: String, workerId: String, running: CoroutineScope) {
    while (true) {
        if (!checked(sessionId) { stillOwnsSession(sessionId, workerId) }) {
            logger.w { "Lost the lease of session $sessionId. Shutting down worker $workerId." }
            running.cancel(CancellationException("Lease lost or expired"))
            return
        }
        repeat(PAUSE_CHECKS_PER_RENEWAL) {
            delay(PAUSE_CHECK_MS.milliseconds)
            if (!checked(sessionId) { sessions.getSession(sessionId)?.status != PAUSED }) {
                logger.i { "Session $sessionId was paused. Shutting down worker $workerId gracefully." }
                running.cancel(CancellationException("Session paused via database state"))
                return
            }
        }
    }
}

/** The answer of one [check], or `true` when it fails: one missed check does not stop a session, the next one decides. */
private suspend fun checked(sessionId: String, check: suspend () -> Boolean): Boolean =
    catch({ check() }) { error ->
        logger.w(error) { "Could not check session $sessionId; trying again." }
        true
    }
