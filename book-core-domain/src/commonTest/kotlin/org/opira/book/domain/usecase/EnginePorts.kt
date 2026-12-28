package org.opira.book.domain.usecase

import org.opira.book.application.ports.outbound.collection.api.ApiResumePorts
import org.opira.book.application.ports.outbound.collection.api.ApiStartPorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingResumePorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStartPorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseManager
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder

/** Every port the API engine receives as a group, played by the stores and the observer of a test. */
internal class ApiEnginePorts(
    sessions: CollectionSessionRepository,
    queue: CollectionQueueRepository,
    leases: ActiveSessionLeaseManager,
    observer: ApiIntegrationEngineObserver,
) : ApiStartPorts,
    ApiResumePorts,
    CollectionSessionRepository by sessions,
    CollectionQueueRepository by queue,
    ActiveSessionLeaseManager by leases,
    ApiIntegrationEngineObserver by observer {

    constructor(repo: FakeCollectionSessionRepository, leases: ActiveSessionLeaseManager, observer: ApiIntegrationEngineObserver) :
        this(repo, repo, leases, observer)
}

/**
 * Every port the scraping engine receives as a group, played by the stores and the observer of a test. A harvest that fails
 * throws, unless the test says what to do with [failureHandler].
 */
internal class ScrapingEnginePorts(
    sessions: CollectionSessionRepository,
    queue: CollectionQueueRepository,
    leases: ActiveSessionLeaseManager,
    observer: ScrapingEngineObserver,
    failureHandler: HarvestingFailureHandler,
) : ScrapingStartPorts,
    ScrapingResumePorts,
    CollectionSessionRepository by sessions,
    CollectionQueueRepository by queue,
    ActiveSessionLeaseManager by leases,
    ScrapingEngineObserver by observer,
    HarvestingFailureHandler by failureHandler {

    constructor(
        repo: FakeCollectionSessionRepository,
        leases: ActiveSessionLeaseManager,
        observer: ScrapingEngineObserver,
        failureHandler: HarvestingFailureHandler = HarvestingFailureHandler { _, error -> throw error },
    ) : this(repo, repo, leases, observer, failureHandler)
}

/** For the tests whose sessions have all their URLs in the queue already. */
internal val NOTHING_TO_HARVEST = SearchCatalogHarvester { _, _ -> }

/** For the tests that do not look at where a session runs. */
internal val RUNTIME_NOT_RECORDED = SessionRuntimeRecorder { }
