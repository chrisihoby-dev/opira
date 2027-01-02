package org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.scraping

import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingResumePorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStartPorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.application.usecase.collection.scraping.startStatefulScraping
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape

/**
 * Inbound strategy coordinating web-scraping collection sessions (HTML extraction, crawling, and catalog harvesting).
 */
class ScrapingCollectionStrategy(
    private val startPorts: ScrapingStartPorts,
    private val resumePorts: ScrapingResumePorts,
    private val harvestCatalog: SearchCatalogHarvester,
    private val convertUrls: ScopedUrlToScrapedItemConverter,
    private val storeBooks: CollectedBookStorer,
    private val recordRuntime: SessionRuntimeRecorder,
) {

    suspend fun start(session: WebScrape.SearchSession) {
        startStatefulScraping(
            session = session,
            ports = startPorts,
            harvestCatalog = harvestCatalog,
            convertUrls = convertUrls,
            storeBooks = storeBooks,
            recordRuntime = recordRuntime
        )
    }

    suspend fun resume(session: WebScrape.SearchSession, concurrency: Int?, delayMs: Long?) {
        resumeStatefulScraping(
            sessionId = session.id,
            concurrency = concurrency,
            delayMs = delayMs,
            ports = resumePorts,
            harvestCatalog = harvestCatalog,
            convertUrls = convertUrls,
            storeBooks = storeBooks,
            recordRuntime = recordRuntime
        )
    }
}




