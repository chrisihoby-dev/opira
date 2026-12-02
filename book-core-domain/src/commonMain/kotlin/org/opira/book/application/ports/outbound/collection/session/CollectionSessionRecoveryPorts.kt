package org.opira.book.application.ports.outbound.collection.session

import kotlin.time.Instant
import org.opira.book.domain.model.book.scraped.CollectionSession

/**
 * Pure functional outbound port for retrieving collection sessions currently in active non-terminal states.
 */
fun interface ActiveCollectionSessionsFetcher {
    suspend operator fun invoke(): List<CollectionSession>
}

/**
 * Pure functional outbound port for recording session failure with diagnostic error and end timestamp.
 */
fun interface CollectionSessionFailureRecorder {
    suspend operator fun invoke(sessionId: String, error: String, endedAt: Instant)
}
