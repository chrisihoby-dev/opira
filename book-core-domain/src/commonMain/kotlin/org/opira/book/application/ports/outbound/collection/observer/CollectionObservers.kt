package org.opira.book.application.ports.outbound.collection.observer

/**
 * Observer notification when a collection session begins.
 */
fun interface SessionStartedObserver {
    suspend fun onSessionStarted(sessionId: String, target: String)
}

/**
 * Observer notification when catalog harvesting completes.
 */
fun interface HarvestCompletedObserver {
    suspend fun onHarvestCompleted(sessionId: String, count: Int)
}

/**
 * Observer notification when a batch of items is processed.
 */
fun interface BatchScrapedObserver {
    suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int)
}

/**
 * Observer notification when a session successfully finishes.
 */
fun interface SessionCompletedObserver {
    suspend fun onSessionCompleted(sessionId: String)
}

/**
 * Observer notification when a session is paused.
 */
fun interface SessionPausedObserver {
    suspend fun onSessionPaused(sessionId: String)
}
