package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import org.opira.book.application.ports.outbound.collection.session.CollectionSessionConfigUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionCountsUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionCreator
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionEndUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionHarvestingStatusUpdater
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPageProvider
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
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRevoker

/** All that the session store does. The engines never receive it: each step declares the ports it needs. */
interface CollectionSessionRepository :
    CollectionSessionCreator,
    CollectionSessionProvider,
    CollectionSessionPageProvider,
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

/** All that the lease table does, taking a lease away from a stopped worker included. */
interface ActiveSessionLeaseRepository : ActiveSessionLeaseManager, SessionLeaseRevoker
