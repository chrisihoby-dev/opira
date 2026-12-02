package org.opira.book.application.ports.outbound.collection.api

import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseManager
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer

interface ApiIntegrationStatePorts {
    val sessionRepository: CollectionSessionRepository
    val queueRepository: CollectionQueueRepository
    val leaseManager: ActiveSessionLeaseManager

    /**
     * Records which build of the worker owns a session. Defaults to a no-op so implementers that do not track it stay
     * unchanged.
     */
    val runtimeRecorder: SessionRuntimeRecorder get() = SessionRuntimeRecorder { }
}

interface ApiIntegrationExecutionPorts {
    val fetcher: ApiBooksPageFetcher
    val storer: CollectedBookStorer
}
