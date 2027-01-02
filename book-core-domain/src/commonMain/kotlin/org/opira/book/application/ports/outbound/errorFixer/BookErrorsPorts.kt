package org.opira.book.application.ports.outbound.errorFixer

import arrow.core.NonEmptyList
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.model.SearchResultModel

/**
 * Outbound port for persisting domain validation and integration errors.
 */
fun interface BookErrorsSaver {
    suspend operator fun invoke(bookErrors: NonEmptyList<BaseBookDomainError>)
}

/**
 * Outbound port for the paginated search of the books that have errors. It has the same shape as the search of the valid
 * books (`BooksPaginatedSearcher`) but is a type of its own, so the compiler refuses one where the other is expected.
 */
fun interface ErroneousBooksPaginatedSearcher {
    suspend operator fun invoke(query: BookSearchQuery): SearchResultModel
}

/**
 * Outbound port for fetching details of an erroneous book by ID.
 */
fun interface ErroneousBookDetailsFetcher {
    suspend operator fun invoke(id: String): ErroneousBookItem?
}
