package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos

/**
 * Inbound port for validating and integrating collected books into domain storage.
 */
fun interface CollectedBooksIntegrationUseCase {
    /**
     * Processes and stores a list of collected books, validating entities and reporting metrics.
     *
     * @param books The list of raw collected book items.
     * @param authorsRequired Whether author details are mandatory for book validation.
     * @return [ProcessReportModel] detailing success, failure, and error counts.
     */
    suspend operator fun invoke(
        books: List<CollectedBookInfos>,
        authorsRequired: Boolean
    ): ProcessReportModel
}

/**
 * Convenience extension operator to execute book integration with default `authorsRequired = true`.
 */
suspend operator fun CollectedBooksIntegrationUseCase.invoke(
    books: List<CollectedBookInfos>
): ProcessReportModel = invoke(books, true)
