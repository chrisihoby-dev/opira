package org.opira.book.application.ports.outbound.collection.session

import kotlin.time.Instant
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus

/**
 * Pure functional outbound port for retrieving collection sessions currently in active non-terminal states.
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
