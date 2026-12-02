package org.opira.book.application.ports.outbound.collection.scraping

/**
 * Outbound port for handling failure events encountered during catalog harvesting.
 */
fun interface HarvestingFailureHandler {
    /**
     * Handles a failure occurring during the harvesting phase of a collection session.
     *
     * @param sessionId The unique ID of the session that encountered the error.
     * @param error The root cause throwable.
     */
    suspend fun handleFailure(sessionId: String, error: Throwable)
}
