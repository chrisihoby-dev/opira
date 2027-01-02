package org.opira.book.application.ports.outbound.collection.scraping

import org.opira.book.application.ports.outbound.collection.observer.BatchScrapedObserver
import org.opira.book.application.ports.outbound.collection.observer.HarvestCompletedObserver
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
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseAcquirer
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseReleaser
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRenewer

/*
 * The ports of the scraping engine, grouped by the step that receives them. Each group holds exactly what its step needs,
 * and a larger group is built on smaller ones, so a step hands the next one its ports without naming them. The ports
 * called like a function (`harvestCatalog(session)`, `convertUrls { … }`, `storeBooks(books)`) are received on their own.
 */

/** Scraping and storing one batch of URLs. */
interface ScrapingBatchPorts :
    ItemStatusUpdater,
    CollectionSessionCountsUpdater,
    CollectionSessionPauseCasUpdater,
    BatchScrapedObserver,
    SessionPausedObserver

/** Working through the queue of a session until it is empty, paused, or taken by another worker. */
interface ScrapingQueuePorts :
    ScrapingBatchPorts,
    CollectionSessionProvider,
    CollectionSessionStatusCasUpdater,
    CollectionSessionEndUpdater,
    PendingItemClaimer,
    ProcessingItemsReverter,
    SessionLeaseRenewer,
    SessionCompletedObserver

/** Reading the catalog of the source and queueing the URLs it gives. */
interface HarvestingPorts :
    CollectionSessionProvider,
    CollectionSessionStatusCasUpdater,
    CollectionSessionCountsUpdater,
    CollectionSessionHarvestingStatusUpdater,
    QueueItemInserter,
    HarvestCompletedObserver,
    HarvestingFailureHandler

/** Harvesting and working through the queue, side by side. */
interface ScrapingWorkerPorts : ScrapingQueuePorts, HarvestingPorts

/** Starting a new session, then doing its work. */
interface ScrapingStartPorts :
    ScrapingWorkerPorts,
    SessionLeaseAcquirer,
    SessionLeaseReleaser,
    CollectionSessionStatusUpdater,
    SessionStartedObserver

/** Taking up a paused session, then doing its work. */
interface ScrapingResumePorts :
    ScrapingWorkerPorts,
    SessionLeaseAcquirer,
    SessionLeaseReleaser,
    CollectionSessionConfigUpdater,
    SessionStartedObserver
