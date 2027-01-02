package org.opira.book.application.ports.outbound.collection.api

import org.opira.book.application.ports.outbound.collection.observer.BatchScrapedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionCompletedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionPausedObserver
import org.opira.book.application.ports.outbound.collection.observer.SessionStartedObserver
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionConfigUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionCountsUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionEndUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionHarvestingStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionProvider
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusCasUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.ItemStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.PendingItemClaimer
import org.opira.book.application.ports.outbound.collection.session.ProcessingItemsReverter
import org.opira.book.application.ports.outbound.collection.session.QueueItemInserter
import org.opira.book.application.ports.outbound.collection.session.QueueItemProvider
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseAcquirer
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseReleaser
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRenewer

/*
 * The ports of the API engine, grouped by the step that receives them. Each group holds exactly what its step needs, and
 * a larger group is built on a smaller one, so a step hands the next one its ports without naming them. The ports called
 * like a function (`fetchPage(query)`, `storeBooks(books)`) are received on their own.
 */

/** Fetching and storing one batch of pages, then queueing the pages that follow. */
interface ApiBatchPorts :
    QueueItemProvider,
    QueueItemInserter,
    ItemStatusUpdater,
    CollectionSessionCountsUpdater,
    CollectionSessionPauseCasUpdater,
    BatchScrapedObserver,
    SessionPausedObserver

/** Working through the queue of a session until it is empty, paused, or taken by another worker. */
interface ApiQueuePorts :
    ApiBatchPorts,
    CollectionSessionProvider,
    CollectionSessionStatusCasUpdater,
    CollectionSessionHarvestingStatusUpdater,
    CollectionSessionEndUpdater,
    PendingItemClaimer,
    SessionLeaseRenewer,
    SessionCompletedObserver

/** Starting a new session, then working through its queue. */
interface ApiStartPorts :
    ApiQueuePorts,
    SessionLeaseAcquirer,
    SessionLeaseReleaser,
    CollectionSessionStatusUpdater,
    SessionStartedObserver

/** Taking up a paused session, then working through its queue. */
interface ApiResumePorts :
    ApiQueuePorts,
    SessionLeaseAcquirer,
    SessionLeaseReleaser,
    ProcessingItemsReverter,
    CollectionSessionConfigUpdater,
    SessionStartedObserver
