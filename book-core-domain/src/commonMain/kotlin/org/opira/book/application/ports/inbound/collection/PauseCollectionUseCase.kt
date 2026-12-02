package org.opira.book.application.ports.inbound.collection

/**
 * Inbound port for pausing an active collection session.
 */
fun interface PauseCollectionUseCase {
    /**
     * Pauses the collection session identified by [sessionId].
     *
     * @param sessionId The unique identifier of the collection session.
     */
    suspend operator fun invoke(sessionId: String)
}
