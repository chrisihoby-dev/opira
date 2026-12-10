package org.opira.bookapi.application.adapters.inbound.book.handler

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.response.respond
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.routes.BookDetail
import org.opira.common.routes.BookSearchRouting.Books
import org.opira.common.routes.BookSearchRouting.ErroneousBooks
import org.opira.common.routes.ErroneousBookDetail
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles search requests for valid books matching query, pagination, source, language, category, author and year
 * criteria. A parameter that is out of bounds or unknown is a client error (400), see [invalidSearchParameter].
 */
fun handleBookSearch(bookSearchService: BookSearchService): KtorTypedRequestHandlerFn<Books> = {
    val problem = it.invalidSearchParameter()
    if (problem != null) {
        call.respond(BadRequest, problem)
    } else {
        val filter = when (it.source?.uppercase()) {
            "SCRAP" -> BookSourceFilter.ScrapedOnly
            "API" -> BookSourceFilter.ApiOnly
            else -> BookSourceFilter.All
        }
        val query = BookSearchQuery(
            searchTerm = it.searchTerm.orEmpty(),
            page = it.page,
            pageSize = it.pageSize,
            sourceFilter = filter,
            afterId = it.afterId,
            filters = it.toFilters(),
        )
        val response = bookSearchService.findBooksBySearchTerm(query, withFacets = it.facets)
        call.respond(
            status = if (response is BookSearchResponse) OK else InternalServerError,
            message = response
        )
    }
}

/**
 * Handles search requests for erroneous books matching query, pagination, source and what is missing.
 *
 * `missing` and `present` name mandatory fields from a closed set; an unknown name, or an `afterId` that is not a
 * plausible id, is a client error (400), never passed to the database.
 */
fun handleBookSearchError(bookSearchService: BookSearchService): KtorTypedRequestHandlerFn<ErroneousBooks> = {
    val problem = it.invalidParameter()
    if (problem != null) {
        call.respond(BadRequest, problem)
    } else {
        val filter = when (it.source?.uppercase()) {
            "SCRAP" -> BookSourceFilter.ScrapedOnly
            "API" -> BookSourceFilter.ApiOnly
            else -> BookSourceFilter.All
        }
        val query = BookSearchQuery(
            searchTerm = it.searchTerm.orEmpty(),
            page = it.page,
            pageSize = it.pageSize,
            sourceFilter = filter,
            missing = it.missing.toMissingFields(),
            present = it.present.toMissingFields(),
            afterId = it.afterId,
        )
        val response = bookSearchService.findIncorrectBooks(query)
        call.respond(
            status = if (response is ErroneousBookSearchResponse) OK else InternalServerError,
            message = response
        )
    }
}

private const val MAX_ID_LENGTH = 64

/** What is wrong with the filter parameters, or `null` when they are fine. */
private fun ErroneousBooks.invalidParameter(): String? {
    val unknown = (missing + present).filter { MissingField.fromKey(it) == null }
    return when {
        unknown.isNotEmpty() ->
            "Unknown field: ${unknown.joinToString(", ")}. Use one of ${MissingField.entries.joinToString { it.key }}."
        (afterId?.length ?: 0) > MAX_ID_LENGTH -> "afterId is not a valid id."
        else -> null
    }
}

private fun List<String>.toMissingFields(): Set<MissingField> = mapNotNull(MissingField::fromKey).toSet()

/**
 * Handles requests for detailed information of a single valid book by ID.
 */
fun handleBookDetail(bookSearchService: BookSearchService): KtorTypedRequestHandlerFn<BookDetail> = { request ->
    val response = bookSearchService.getBookById(request.id)
    if (response != null) {
        call.respond(OK, response)
    } else {
        call.respond(NotFound, "Book not found")
    }
}

/**
 * Handles requests for detailed information of a single erroneous book by ID.
 */
fun handleErroneousBookDetail(
    bookSearchService: BookSearchService
): KtorTypedRequestHandlerFn<ErroneousBookDetail> = { request ->
    val response = bookSearchService.getErroneousBookById(request.id)
    if (response != null) {
        call.respond(OK, response)
    } else {
        call.respond(NotFound, "Erroneous book not found")
    }
}
