package org.opira.book.domain.usecase

import org.opira.book.application.ports.outbound.collection.api.ApiResumePorts
import org.opira.book.application.ports.outbound.collection.api.ApiStartPorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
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

/** For the tests that do not look at where a session runs. */
internal val RUNTIME_NOT_RECORDED = SessionRuntimeRecorder { }
