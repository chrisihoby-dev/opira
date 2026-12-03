package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.scraped.CollectionSessionStatus

/** What became of a request to pause a session. */
sealed interface PauseOutcome {
    /** The session is now paused. */
    data object Paused : PauseOutcome

    /**
     * The session was no longer pausable when the pause was applied: it completed, failed or was paused by the engine
     * meanwhile. [currentStatus] is the status it kept, or null if the session is gone.
     */
    data class NotPaused(val currentStatus: CollectionSessionStatus?) : PauseOutcome
}

/**
 * Inbound port for pausing an active collection session.
 */
fun interface PauseCollectionUseCase {
    /**
     * Pauses the collection session identified by [sessionId], only if it is still pausable.
     *
     * @param sessionId The unique identifier of the collection session.
     * @return [PauseOutcome.Paused], or [PauseOutcome.NotPaused] with the status the session kept.
     */
    suspend operator fun invoke(sessionId: String): PauseOutcome
}
