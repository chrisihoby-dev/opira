package org.opira.scrapapi.scraper.application.ports.outbound.catalog

import kotlinx.coroutines.flow.Flow
import org.opira.book.domain.model.book.scraped.RouteInfos

/**
 * Outbound port that streams the book routes (identifier and URL) a source returns for a search, in batches.
 *
 * It is the source-specific half of catalog harvesting: each source's `SearchCatalogHarvester` adapter decides whether a
 * session concerns it and how to resume, then delegates the source mechanics to an implementation of this port
 * (HTTP paging for Gutenberg).
 *
 * Unlike other ports, `invoke` is not `suspend`: it returns a cold [Flow], whose work runs when it is collected.
 */
fun interface BookUrlFinder {
    /**
     * @param startIndex 1-based position to resume from. A source that cannot resume ignores it.
     */
    operator fun invoke(rootUrl: String, searchText: String, startIndex: Int): Flow<List<RouteInfos>>

    operator fun invoke(rootUrl: String, searchText: String): Flow<List<RouteInfos>> {
        return invoke(rootUrl, searchText, 1)
    }
}
