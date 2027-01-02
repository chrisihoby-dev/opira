package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectionType

/**
 * Inbound port for validating and integrating collected books into domain storage.
 */
fun interface CollectedBooksIntegrationUseCase {
    /**
     * Processes and stores a list of collected books, validating entities and reporting metrics.
     *
     * @param books The list of raw collected book items.
     * @param source How the books were collected: their errors are recorded under it.
     * @param authorsRequired Whether author details are mandatory for book validation.
     * @return what became of the batch.
     */
    suspend operator fun invoke(
        books: List<CollectedBookInfos>,
        source: CollectionType,
        authorsRequired: Boolean
    ): IntegrationOutcome
}

/** What became of a batch handed to [CollectedBooksIntegrationUseCase]. */
sealed interface IntegrationOutcome {
    /** Every valid book is saved. [report] says how each item did, the books refused as invalid included. */
    data class Integrated(val report: ProcessReportModel) : IntegrationOutcome

    /** The valid books could not be saved, so the batch must be sent again: sending it twice stores each book once. */
    data object NotSaved : IntegrationOutcome
}

/**
 * Convenience extension operator to execute book integration with default `authorsRequired = true`.
 */
suspend operator fun CollectedBooksIntegrationUseCase.invoke(
    books: List<CollectedBookInfos>,
    source: CollectionType
): IntegrationOutcome = invoke(books, source, true)
