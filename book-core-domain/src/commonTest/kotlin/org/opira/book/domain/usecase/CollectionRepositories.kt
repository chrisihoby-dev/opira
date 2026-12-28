package org.opira.book.domain.usecase

import org.opira.book.application.ports.outbound.collection.observer.BatchScrapedObserver
import org.opira.book.application.ports.outbound.collection.observer.HarvestCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionStartedObserver
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionConfigUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionCountsUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionCreator
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionEndUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionHarvestingStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionsProvider
import org.opira.book.application.ports.outbound.collection.session.ItemStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.PendingItemClaimer
import org.opira.book.application.ports.outbound.collection.session.ProcessingItemsReverter
import org.opira.book.application.ports.outbound.collection.session.QueueItemInserter
import org.opira.book.application.ports.outbound.collection.session.QueueItemProvider
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseAcquirer
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseReleaser
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRenewer

// What one fake plays in the engine tests. The engines never receive these: each step declares the ports it needs.

/** All that the session store does. The engines never receive it: each step declares the ports it needs. */
interface CollectionSessionRepository :
    CollectionSessionCreator,
    CollectionSessionProvider,
    CollectionSessionsProvider,
    CollectionSessionStatusUpdater,
    CollectionSessionStatusCasUpdater,
    CollectionSessionPauseCasUpdater,
    CollectionSessionHarvestingStatusUpdater,
    CollectionSessionCountsUpdater,
    CollectionSessionEndUpdater,
    CollectionSessionConfigUpdater

/** All that the queue of URLs and API pages does. */
interface CollectionQueueRepository :
    QueueItemInserter,
    QueueItemProvider,
    ItemStatusUpdater,
    PendingItemClaimer,
    ProcessingItemsReverter

/** What a worker does with the lease of its own session. */
interface ActiveSessionLeaseManager : SessionLeaseAcquirer, SessionLeaseRenewer, SessionLeaseReleaser

/** What the scraping engine reports. */
interface ScrapingEngineObserver :
    SessionStartedObserver,
    HarvestCompletedObserver,
    BatchScrapedObserver,
    SessionCompletedObserver,
    SessionPausedObserver

/** What the API engine reports. */
interface ApiIntegrationEngineObserver :
    SessionStartedObserver,
    BatchScrapedObserver,
    SessionCompletedObserver,
    SessionPausedObserver
