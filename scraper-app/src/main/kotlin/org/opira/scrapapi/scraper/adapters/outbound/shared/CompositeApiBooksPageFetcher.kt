package org.opira.scrapapi.scraper.adapters.outbound.shared

import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.domain.model.book.scraped.DataSource

/**
 * Sends each API page query to the fetcher of the source the query names. Several sources may share one query shape, so
 * the routing is by source, never by shape. Adding an API source means adding its fetcher to [fetchers] in the wiring.
 */
class CompositeApiBooksPageFetcher(
    private val fetchers: Map<DataSource, ApiBooksPageFetcher>
) : ApiBooksPageFetcher {
    override suspend fun invoke(query: ApiFetchQuery): ApiFetchResult =
        fetchers[query.dataSource]?.invoke(query)
            ?: ApiFetchResult.FatalError.GenericError("No API fetcher is wired for ${query.dataSource}")
}
