package org.opira.book.application.ports.outbound.collection.scraping

import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.RouteInfos

/**
 * Callback the domain hands to [SearchCatalogHarvester]: it receives each batch of discovered routes.
 */
fun interface BookUrlHandler {
    suspend operator fun invoke(routes: List<RouteInfos>)
}

/**
 * Outbound port for streaming discovery of catalog and search result URLs from target sources.
 */
fun interface SearchCatalogHarvester {
    /**
     * Executes catalog traversal for the given [session], calling [onChunk] for discovered route items.
     *
     * @param session The active web scraping session.
     * @param onChunk Callback invoked for each discovered batch of [RouteInfos].
     */
    suspend operator fun invoke(
        session: WebScrape,
        onChunk: BookUrlHandler
    )
}
