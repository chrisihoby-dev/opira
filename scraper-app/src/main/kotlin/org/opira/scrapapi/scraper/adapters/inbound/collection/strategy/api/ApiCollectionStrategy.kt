package org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.api

import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiResumePorts
import org.opira.book.application.ports.outbound.collection.api.ApiStartPorts
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.domain.model.book.scraped.CollectionSession

/**
 * Inbound strategy coordinating REST/JSON API-based collection sessions (paginated indexing and remote API queries).
 */
class ApiCollectionStrategy(
    private val startPorts: ApiStartPorts,
    private val resumePorts: ApiResumePorts,
    private val fetchPage: ApiBooksPageFetcher,
    private val storeBooks: CollectedBookStorer,
    private val recordRuntime: SessionRuntimeRecorder
) {
    suspend fun start(session: CollectionSession.ApiCollection) {
        startStatefulApiIntegration(
            session = session,
            ports = startPorts,
            fetchPage = fetchPage,
            storeBooks = storeBooks,
            recordRuntime = recordRuntime
        )
    }

    suspend fun resume(session: CollectionSession.ApiCollection, concurrency: Int?, delayMs: Long?) {
        resumeStatefulApiIntegration(
            sessionId = session.id,
            concurrency = concurrency,
            delayMs = delayMs,
            ports = resumePorts,
            fetchPage = fetchPage,
            storeBooks = storeBooks,
            recordRuntime = recordRuntime
        )
    }
}

