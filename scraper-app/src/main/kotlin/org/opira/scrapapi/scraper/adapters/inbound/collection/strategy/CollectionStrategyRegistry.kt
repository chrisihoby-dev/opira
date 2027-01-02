package org.opira.scrapapi.scraper.adapters.inbound.collection.strategy

import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.api.ApiCollectionStrategy
import org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.scraping.ScrapingCollectionStrategy

/**
 * Inbound registry routing incoming collection sessions to their extraction-type strategy (Web Scraping vs API).
 */
class CollectionStrategyRegistry(
    private val scrapingStrategies: Map<DataSource, ScrapingCollectionStrategy>,
    private val apiCollectionStrategy: ApiCollectionStrategy
) {
    suspend fun start(session: CollectionSession) {
        when (session) {
            is WebScrape.SearchSession -> {
                val strategy = scrapingStrategies[session.dataSource]
                    ?: throw IllegalArgumentException("Unsupported data source for search session: ${session.dataSource}")
                strategy.start(session)
            }
            is CollectionSession.ApiCollection -> apiCollectionStrategy.start(session)
        }
    }

    /** Resumes [session] at the pace asked for; a `null` keeps the stored value. */
    suspend fun resume(session: CollectionSession, concurrency: Int?, delayMs: Long?) {
        when (session) {
            is WebScrape.SearchSession -> {
                val strategy = scrapingStrategies[session.dataSource]
                    ?: throw IllegalArgumentException("Unsupported data source for search session: ${session.dataSource}")
                strategy.resume(session, concurrency, delayMs)
            }
            is CollectionSession.ApiCollection -> apiCollectionStrategy.resume(session, concurrency, delayMs)
        }
    }
}
