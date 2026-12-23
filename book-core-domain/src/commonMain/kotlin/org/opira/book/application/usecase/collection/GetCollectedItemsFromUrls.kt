package org.opira.book.application.usecase.collection

import co.touchlab.kermit.Logger
import arrow.fx.coroutines.parMap
import kotlin.time.Clock.System.now
import org.opira.book.application.ports.outbound.collection.scraping.UrlScraperSelector
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.RouteInfos.UrlInfosRoute

private val logger = Logger.withTag("GetCollectedItemsUseCase")
private const val SCRAPING_CONCURRENCY_LIMIT = 3

/**
 * Scrapes the given addresses, each with the scraper that reads its site, and stores what was collected. The results
 * come back in the order of [urls]. An address no scraper reads is answered with a [BookPageError] and never fetched.
 *
 * The caller gets the books even when they could not be stored: it asked for them and still holds them, so nothing is
 * lost. The failure is logged.
 */
context(
    selectScraper: UrlScraperSelector,
    collectedBookStorer: CollectedBookStorer
)
suspend fun getCollectedItemsFromUrls(urls: List<String>): List<CollectedBookInfos> {
    val startTime = now()
    logger.i { "Starting concurrent collection of ${urls.size} specific URLs" }

    val resultsByPosition = urls.withIndex()
        .groupBy({ selectScraper(it.value) }, { it })
        .flatMap { (scraper, group) ->
            val results = if (scraper == null) {
                group.map { BookPageError("No scraper reads the site of this address", it.value) }
            } else {
                scraper { converter ->
                    group.parMap(concurrency = SCRAPING_CONCURRENCY_LIMIT) { converter(UrlInfosRoute(it.value)) }
                }
            }
            group.map { it.index }.zip(results)
        }
        .toMap()
    val scrapItemInfos = urls.indices.map { resultsByPosition.getValue(it) }
    val books = scrapItemInfos.filterIsInstance<CollectedBook>()
    when (val outcome = collectedBookStorer(books)) {
        is StoreOutcome.Stored -> logger.i { "Stored the collected books: ${outcome.report}" }
        is StoreOutcome.NotStored -> logger.e { "${books.size} collected books were returned but not stored: ${outcome.reason}" }
    }
    if (scrapItemInfos.any { it !is CollectedBook }) {
        logger.w { "Non-book items found: ${scrapItemInfos.filterNot { it is CollectedBook }}" }
    }

    val duration = now() - startTime
    logger.i { "Completed collection of ${urls.size} URLs in ${duration.inWholeMilliseconds}ms. Successfully collected: ${books.size} books." }
    return scrapItemInfos
}
