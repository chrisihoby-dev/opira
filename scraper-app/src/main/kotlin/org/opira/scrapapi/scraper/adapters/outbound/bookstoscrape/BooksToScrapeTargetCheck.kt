package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.scrapapi.scraper.adapters.outbound.shared.searchParserLogger
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.CollectionTargetCheck

/**
 * Rejects a `books.toscrape.com` session whose search text matches no category of the site, naming the categories, so
 * the user corrects it at once instead of meeting a session that completes with no book.
 *
 * Other targets, and a blank text (the whole catalogue), pass. When the category list cannot be read, the target passes
 * too: the session then meets the site's real answer and pauses with it.
 */
context(httpClient: HttpClient)
fun createBooksToScrapeTargetCheck(
    rootUrl: String,
    selectorsConfig: BooksToScrapeSelectorsConfig = BooksToScrapeSelectorsConfig(),
): CollectionTargetCheck = CollectionTargetCheck { target ->
    val wanted = when {
        target is CollectionTarget.WebScrape.SearchSession && target.dataSource == DataSource.BOOKS_TO_SCRAPE ->
            target.searchQuery?.trim().orEmpty()
        else -> ""
    }
    if (wanted.isEmpty()) return@CollectionTargetCheck null

    val categories = runCatching { fetchCategories(rootUrl, selectorsConfig) }.getOrElse { error ->
        if (error is CancellationException) throw error
        searchParserLogger.warn("Could not read the books.toscrape.com categories to check '$wanted': ${error.message}")
        return@CollectionTargetCheck null
    }
    when {
        categories.isEmpty() || matchingCategory(categories, wanted) != null -> null
        else -> "books.toscrape.com has no category matching '$wanted'. Its categories are: " +
            categories.joinToString(", ") { it.name } + "."
    }
}
