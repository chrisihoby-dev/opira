package org.opira.book.application.ports.inbound.collection

/**
 * Inbound port for launching a new collection session.
 */
fun interface StartCollectionUseCase {
    /**
     * Starts a collection session targeting the specified [CollectionTarget].
     *
     * @param target Configuration parameters for the collection session.
     * @return The unique session ID of the launched session.
     */
    suspend operator fun invoke(target: CollectionTarget): String
}
