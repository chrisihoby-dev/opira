package org.opira.scrapapi.scraper.adapters.inbound.collection.strategy.api

import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.domain.model.book.scraped.CollectionSession

/**
 * Inbound strategy coordinating REST/JSON API-based collection sessions (paginated indexing and remote API queries).
 */
class ApiCollectionStrategy(
    private val statePorts: ApiIntegrationStatePorts,
    private val executionPorts: ApiIntegrationExecutionPorts,
    private val engineObserver: ApiIntegrationEngineObserver
) {
    suspend fun start(session: CollectionSession.ApiCollection) {
        startStatefulApiIntegration(
            session = session,
            statePorts = statePorts,
            executionPorts = executionPorts,
            engineObserver = engineObserver
        )
    }

    suspend fun resume(session: CollectionSession.ApiCollection) {
        resumeStatefulApiIntegration(
            sessionId = session.id,
            statePorts = statePorts,
            executionPorts = executionPorts,
            engineObserver = engineObserver
        )
    }
}

