package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.scraped.CollectionSession

/**
 * Inbound port for querying a collection session by its identifier.
 */
fun interface GetCollectionSessionUseCase {
    /**
     * Retrieves the collection session identified by [sessionId].
     *
     * @param sessionId The unique identifier of the collection session.
     * @return The [CollectionSession] model if found, or `null` otherwise.
     */
    suspend operator fun invoke(sessionId: String): CollectionSession?
}
