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
 * Pure functional outbound port for recording session failure with diagnostic error and end timestamp, in one
 * conditional update: the session is failed only if its status is still [expected], the one recovery read, so a
 * session that a worker started (or that ended) in the meantime keeps its new status.
 *
 * @return `true` if the session was failed, `false` if it was gone or no longer [expected].
 */
fun interface CollectionSessionFailureRecorder {
    suspend operator fun invoke(
        sessionId: String,
        expected: CollectionSessionStatus,
        error: String,
        endedAt: Instant,
    ): Boolean
}
