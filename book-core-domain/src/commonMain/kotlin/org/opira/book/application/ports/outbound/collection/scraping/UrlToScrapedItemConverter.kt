package org.opira.book.application.ports.outbound.collection.scraping

import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.RouteInfos

/**
 * Work the domain runs with the [UrlToScrapedItemConverter] that a [ScopedUrlToScrapedItemConverter] provides for the
 * length of its scope (one browser instance, for example).
 */
fun interface ScrapItemsInfoFn {
    suspend operator fun invoke(converter: UrlToScrapedItemConverter): List<CollectedBookInfos>
}

/**
 * Outbound port for converting an individual URL / route into structured [CollectedBookInfos].
 */
fun interface UrlToScrapedItemConverter {
    suspend operator fun invoke(url: RouteInfos): CollectedBookInfos
}

/**
 * Outbound port providing scoped lifecycle / browser instance access for executing batch URL conversion.
 */
fun interface ScopedUrlToScrapedItemConverter {
    suspend operator fun invoke(
        scrapItemsInfoFn: ScrapItemsInfoFn
    ): List<CollectedBookInfos>
}

/**
 * Outbound port that chooses the scraper able to read an address, by its site. It answers `null` when no scraper reads
 * that site, so an address is never handed to a scraper built for another site (a page parsed with the wrong selectors
 * gives a degraded record). The same scraper instance must be returned for the same site, because addresses are
 * grouped by it.
 */
fun interface UrlScraperSelector {
    operator fun invoke(url: String): ScopedUrlToScrapedItemConverter?
}
