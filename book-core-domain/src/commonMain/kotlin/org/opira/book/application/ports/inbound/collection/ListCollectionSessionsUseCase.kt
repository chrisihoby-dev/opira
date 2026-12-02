package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery

/**
 * Inbound port for querying paginated collection sessions.
 */
fun interface ListCollectionSessionsUseCase {
    /**
     * Retrieves a page of collection sessions matching the specified [query].
     *
     * @param query Filtering and pagination parameters.
     * @return [CollectionSessionPagedResult] containing the sessions and paging metadata.
     */
    suspend operator fun invoke(query: CollectionSessionQuery): CollectionSessionPagedResult
}
