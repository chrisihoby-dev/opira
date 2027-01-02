package org.opira.book.application.ports.inbound.collection

/**
 * Inbound port for resuming a paused collection session.
 */
fun interface ResumeCollectionUseCase {
    /**
     * Resumes the collection session identified by [sessionId] with optional updated parameters, without waiting for it to
     * end. They are applied only if this resume takes the session up, and must already respect the limits of its source.
     *
     * @param sessionId The unique identifier of the collection session.
     * @param concurrency Optional override for session concurrency limit.
     * @param delayMs Optional override for request delay in milliseconds.
     */
    suspend operator fun invoke(sessionId: String, concurrency: Int?, delayMs: Long?)
}
