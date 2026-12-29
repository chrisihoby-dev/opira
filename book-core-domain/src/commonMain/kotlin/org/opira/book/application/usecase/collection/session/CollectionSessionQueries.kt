package org.opira.book.application.usecase.collection.session

import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPageProvider
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery

/**
 * Retrieves a single collection session by its unique identifier.
 *
 * @param sessionId The unique ID of the collection session.
 * @return The [CollectionSession] model if found, or `null` otherwise.
 */
context(sessions: CollectionSessionProvider)
suspend fun getCollectionSession(sessionId: String): CollectionSession? {
    return sessions.getSession(sessionId)
}

/**
 * Queries and retrieves a paginated list of collection sessions based on filter criteria.
 *
 * @param query Query filters including status, type, date range, pagination index, and page size.
 * @return [CollectionSessionPagedResult] containing the matching items and pagination metadata.
 */
context(sessions: CollectionSessionPageProvider)
suspend fun listCollectionSessions(
    query: CollectionSessionQuery
): CollectionSessionPagedResult {
    return sessions.getSessions(query)
}
