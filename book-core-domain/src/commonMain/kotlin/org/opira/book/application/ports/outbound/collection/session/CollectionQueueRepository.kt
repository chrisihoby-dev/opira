package org.opira.book.application.ports.outbound.collection.session

import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.QueuedItemStatus

/**
 * Outbound port for batch inserting new queue items.
 */
fun interface QueueItemInserter {
    suspend fun insertQueuedItems(items: List<CollectionQueueItem>)
}

/**
 * Outbound port for fetching all queued items associated with a session.
 */
fun interface QueueItemProvider {
    suspend fun getQueuedItems(sessionId: String): List<CollectionQueueItem>
}

/**
 * Outbound port for retrieving pending queue items without state transition.
 */
fun interface PendingItemProvider {
    suspend fun getNextPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem>
}

/**
 * Outbound port for atomically updating the status of an individual queue item.
 */
fun interface ItemStatusUpdater {
    suspend fun updateItemStatus(itemId: String, status: QueuedItemStatus, errorMessage: String?)
}

/**
 * Outbound port for claiming pending queue items atomically to prevent duplicate worker processing.
 */
fun interface PendingItemClaimer {
    suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem>
}

/**
 * Outbound port returning items left in flight by a stopped worker (paused, crashed or cancelled)
 * from `PROCESSING` back to `PENDING`, so they are claimed again instead of being silently skipped.
 *
 * Only safe for a caller that owns the session's distributed lease, because it assumes no other worker
 * is processing that session's items.
 *
 * @return the number of items that were reverted.
 */
fun interface ProcessingItemsReverter {
    suspend fun revertProcessingItems(sessionId: String): Int
}

/**
 * Aggregated repository port managing the lifecycle of queued collection tasks (URLs, API pages).
 */
interface CollectionQueueRepository :
    QueueItemInserter,
    QueueItemProvider,
    PendingItemProvider,
    ItemStatusUpdater,
    PendingItemClaimer,
    ProcessingItemsReverter
