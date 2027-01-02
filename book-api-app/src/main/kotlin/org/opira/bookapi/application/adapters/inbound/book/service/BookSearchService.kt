package org.opira.bookapi.application.adapters.inbound.book.service

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.application.ports.outbound.book.BookFacetsFetcher
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.bookResultToBookSearchResponse
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.toBookDto
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.toBookFacetsDto
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.toErroneousBookDto
import org.opira.common.adapters.outbound.book.dtos.BookDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookDto
import org.opira.common.adapters.outbound.book.dtos.SearchResponse

/**
 * Inbound service that orchestrates book searches and maps domain results to transport DTOs.
 *
 * It delegates to domain use cases for searching valid and erroneous books, then converts
 * the domain [org.opira.book.domain.model.book.model.SearchResultModel] into a transport-layer
 * [SearchResponse] using [bookResultToBookSearchResponse].
 */
class BookSearchService(
    private val booksPaginatedSearcher: BooksPaginatedSearcher,
    private val erroneousBooksPaginatedSearcher: ErroneousBooksPaginatedSearcher,
    private val bookDetailsFetcher: BookDetailsFetcher,
    private val erroneousBookDetailsFetcher: ErroneousBookDetailsFetcher,
    /** The DI root binds the real one; the default answers no facets, for callers that never ask for them. */
    private val bookFacetsFetcher: BookFacetsFetcher = BookFacetsFetcher { null },
) {

    /**
     * Searches books matching the query using pagination.
     *
     * With [withFacets], the counts that narrow the search are read at the same time and added to a successful
     * answer. If they cannot be computed the answer carries none: the search itself is not failed by them.
     *
     * @param query the search query containing term, pagination, and filter
     * @param withFacets whether to add the facets to a successful answer
     * @return a transport [SearchResponse] which can be a success, erroneous list, or an error payload
     */
    suspend fun findBooksBySearchTerm(query: BookSearchQuery, withFacets: Boolean = false): SearchResponse =
        coroutineScope {
            val facets = if (withFacets) async { bookFacetsFetcher(query) } else null
            val response = bookResultToBookSearchResponse(booksPaginatedSearcher(query))
            val computed = facets?.await()
            if (response is BookSearchResponse && computed != null) {
                response.copy(facets = toBookFacetsDto(computed))
            } else {
                response
            }
        }

    /**
     * Retrieves books flagged as erroneous using pagination and optional search term filtering.
     *
     * @param query the search query containing term, pagination, and filter
     * @return a transport [SearchResponse] containing erroneous books
     */
    suspend fun findIncorrectBooks(query: BookSearchQuery): SearchResponse =
        bookResultToBookSearchResponse(erroneousBooksPaginatedSearcher(query))

    /**
     * Retrieves the detailed information of a book by its ID.
     */
    suspend fun getBookById(id: String): BookDto? {
        val bookItem = bookDetailsFetcher(id) ?: return null
        return toBookDto(bookItem)
    }

    /**
     * Retrieves the detailed information of an erroneous book by its ID.
     */
    suspend fun getErroneousBookById(id: String): ErroneousBookDto? {
        val erroneousBookItem = erroneousBookDetailsFetcher(id) ?: return null
        return toErroneousBookDto(erroneousBookItem)
    }
}
