package org.opira.book.application.ports.outbound.collection.session

import kotlin.time.Instant
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus

/**
 * Outbound port for fetching the unfinished sessions that no instance is working on any more. Recovery pauses or fails
 * every session returned here, so an implementation must never return one that a healthy instance is running:
 * - a session in progress, harvesting or harvested is returned only if its lease is missing or has expired;
 * - a pending session is returned only after a grace period, long enough for a worker to start it.
 */
fun interface ActiveCollectionSessionsFetcher {
    suspend operator fun invoke(): List<CollectionSession>
}

/**
 * Outbound port for pausing a session that recovery read as abandoned, in one conditional update: the session is paused
 * only if its status is still one of [expectedAnyOf] and no worker holds a live lease on it. Another instance may have
 * recovered it since, and a worker may be running it again: that run keeps its status and its lease.
 *
 * @return `true` if the session was paused, `false` if it was gone, no longer pausable, or held by a worker.
 */
fun interface AbandonedSessionPauser {
    suspend operator fun invoke(
        sessionId: String,
        expectedAnyOf: Set<CollectionSessionStatus>,
        pauseReason: String,
    ): Boolean
}

/**
 * Pure functional outbound port for recording session failure with diagnostic error and end timestamp, in one
 * conditional update: the session is failed only if its status is still [expected], the one recovery read, and no worker
 * holds a live lease on it, so a session that a worker is starting, has started or has ended in the meantime is left alone.
 *
 * @return `true` if the session was failed, `false` if it was gone, no longer [expected], or held by a worker.
 */
fun interface CollectionSessionFailureRecorder {
    suspend operator fun invoke(
        sessionId: String,
        expected: CollectionSessionStatus,
        error: String,
        endedAt: Instant,
    ): Boolean
}
