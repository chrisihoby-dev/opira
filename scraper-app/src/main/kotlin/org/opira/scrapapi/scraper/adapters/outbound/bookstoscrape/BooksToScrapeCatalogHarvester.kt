package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import org.opira.book.application.ports.outbound.collection.scraping.BookUrlHandler
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape.SearchSession
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.BookUrlFinder

/** Harvests the book pages of a `books.toscrape.com` session, resuming after the books already harvested. */
class BooksToScrapeCatalogHarvester(
    private val rootUrl: String,
    private val urlFinder: BookUrlFinder
) : SearchCatalogHarvester {
    override suspend fun invoke(
        session: WebScrape,
        onChunk: BookUrlHandler
    ) {
        if (session is SearchSession && session.dataSource == DataSource.BOOKS_TO_SCRAPE) {
            urlFinder(rootUrl, session.searchQuery.orEmpty(), session.totalHarvested + 1).collect { urls ->
                onChunk(urls)
            }
        }
    }
}
