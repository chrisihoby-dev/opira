package org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.scraping

import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.application.usecase.collection.scraping.startStatefulScraping
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape

/**
 * Inbound strategy coordinating web-scraping collection sessions (HTML extraction, crawling, and catalog harvesting).
 */
class ScrapingCollectionStrategy(
    private val statePorts: ScrapingStatePorts,
    private val executionPorts: ScrapingExecutionPorts,
    private val engineObserver: ScrapingEngineObserver,
) {

    suspend fun start(session: WebScrape.SearchSession) {
        startStatefulScraping(
            session = session,
            statePorts = statePorts,
            executionPorts = executionPorts,
            engineObserver = engineObserver
        )
    }

    suspend fun resume(session: WebScrape.SearchSession) {
        resumeStatefulScraping(
            sessionId = session.id,
            statePorts = statePorts,
            executionPorts = executionPorts,
            engineObserver = engineObserver
        )
    }
}




