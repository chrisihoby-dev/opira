package org.opira.bookapi.application.adapters.inbound.book.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.get
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.book.handler.handleBookDetail
import org.opira.bookapi.application.adapters.inbound.book.handler.handleBookSearch
import org.opira.bookapi.application.adapters.inbound.book.handler.handleBookSearchError
import org.opira.bookapi.application.adapters.inbound.book.handler.handleErroneousBookDetail
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.bookDetailDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.bookSearchDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.erroneousBookDetailDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.erroneousBookSearchDoc
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.BookDetail
import org.opira.common.routes.BookSearchRouting.Books
import org.opira.common.routes.BookSearchRouting.ErroneousBooks
import org.opira.common.routes.ErroneousBookDetail

/**
 * Registers book search and book detail endpoints backed by [BookSearchService].
 *
 * Endpoints:
 * - GET `/search/books?searchTerm=&page=&pageSize=&source=` → returns [org.opira.common.adapters.outbound.book.dtos.BookSearchResponse]
 *   on success or [org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto] on failure.
 * - GET `/books/{id}` → returns [org.opira.common.adapters.outbound.book.dtos.BookDto] containing detailed
 *   information for a specific book on success, or 404 Not Found if missing.
 * - GET `/search/erroneous-books?searchTerm=&page=&pageSize=&source=` → returns
 *   [org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse] on success.
 *   This endpoint is protected with the `auth-jwt` scheme and requires the 'admin' role.
 * - GET `/books/errors/{id}` → returns [org.opira.common.adapters.outbound.book.dtos.ErroneousBookDto] containing detailed
 *   information for a specific erroneous book.
 *   This endpoint is protected with the `auth-jwt` scheme and requires the 'admin' role.
 *
 * Status code policy:
 * - 200 OK for successful responses
 * - 404 Not Found when a specific book or erroneous book ID is not found
 * - 500 Internal Server Error when the service encounters an unexpected failure
 *
 * @param bookSearchService The [BookSearchService] used to perform book queries and detail lookups.
 */
fun Route.bookSearchRoutes(bookSearchService: BookSearchService) {
    get<Books>(RouteConfig::bookSearchDoc, handleBookSearch(bookSearchService))
    get<BookDetail>(RouteConfig::bookDetailDoc, handleBookDetail(bookSearchService))
    authenticate("auth-jwt") {
        withRoles("admin") {
            get<ErroneousBooks>(RouteConfig::erroneousBookSearchDoc, handleBookSearchError(bookSearchService))
            get<ErroneousBookDetail>(RouteConfig::erroneousBookDetailDoc, handleErroneousBookDetail(bookSearchService))
        }
    }
}
