package org.opira.book.domain.usecase

import org.opira.book.application.ports.outbound.collection.api.ApiResumePorts
import org.opira.book.application.ports.outbound.collection.api.ApiStartPorts
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingResumePorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStartPorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder

/** Every port the API engine receives as a group, played by the stores and the observer of a test. */
internal class ApiEnginePorts(
    sessions: SessionPorts,
    queue: QueuePorts,
    leases: LeasePorts,
    observer: ApiObserverPorts,
) : ApiStartPorts,
    ApiResumePorts,
    SessionPorts by sessions,
    QueuePorts by queue,
    LeasePorts by leases,
    ApiObserverPorts by observer {

    constructor(repo: FakeCollectionSessionRepository, leases: LeasePorts, observer: ApiObserverPorts) :
        this(repo, repo, leases, observer)
}

/**
 * Every port the scraping engine receives as a group, played by the stores and the observer of a test. A harvest that fails
 * throws, unless the test says what to do with [failureHandler].
 */
internal class ScrapingEnginePorts(
    sessions: SessionPorts,
    queue: QueuePorts,
    leases: LeasePorts,
    observer: ScrapingObserverPorts,
    failureHandler: HarvestingFailureHandler,
) : ScrapingStartPorts,
    ScrapingResumePorts,
    SessionPorts by sessions,
    QueuePorts by queue,
    LeasePorts by leases,
    ScrapingObserverPorts by observer,
    HarvestingFailureHandler by failureHandler {

    constructor(
        repo: FakeCollectionSessionRepository,
        leases: LeasePorts,
        observer: ScrapingObserverPorts,
        failureHandler: HarvestingFailureHandler = HarvestingFailureHandler { _, error -> throw error },
    ) : this(repo, repo, leases, observer, failureHandler)
}

/** For the tests whose sessions have all their URLs in the queue already. */
internal val NOTHING_TO_HARVEST = SearchCatalogHarvester { _, _ -> }

/** For the tests that do not look at where a session runs. */
internal val RUNTIME_NOT_RECORDED = SessionRuntimeRecorder { }
