package org.opira.book.application.ports.outbound.book

import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.SearchResultModel

/**
 * Outbound port for performing paginated search queries across books.
 */
fun interface BooksPaginatedSearcher {
    suspend operator fun invoke(query: BookSearchQuery): SearchResultModel
}

/**
 * Outbound port for the counts that narrow a valid-book search (see [BookFacets]), computed for the same query as the
 * results. Answers `null` when they cannot be computed: the results are still served without them.
 */
fun interface BookFacetsFetcher {
    suspend operator fun invoke(query: BookSearchQuery): BookFacets?
}

/**
 * Outbound port for fetching details of a specific book by ID.
 */
fun interface BookDetailsFetcher {
    suspend operator fun invoke(id: String): BookItem?
}
