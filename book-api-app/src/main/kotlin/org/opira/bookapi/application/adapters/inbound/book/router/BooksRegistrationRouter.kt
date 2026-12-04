package org.opira.bookapi.application.adapters.inbound.book.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.get
import io.github.smiley4.ktoropenapi.resources.post
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.book.handler.handleBookRegistration
import org.opira.bookapi.application.adapters.inbound.book.handler.handleCopiedCoverSources
import org.opira.bookapi.application.adapters.inbound.book.handler.handleCoverUpload
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.bookCoverUploadDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.bookRegistrationDoc
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.copiedCoverSourcesDoc
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.BookRegistrationRoutes.CopiedCoverSources
import org.opira.common.routes.BookRegistrationRoutes.Covers
import org.opira.common.routes.BookRegistrationRoutes.Register

/**
 * Registers the Book Registration endpoints backed by [BooksRegistrationService] and [BookCoverService].
 *
 * Endpoints (signed-in admins only: they write to the catalog or its storage, or tell how this stack copies covers):
 * - POST `/books/register` with body [BookInfosRequest] → validates and registers a single book.
 * - POST `/books/covers` with the image file as body → stores the cover and answers its path.
 * - GET `/books/covers/copied-sources` → the sources whose collected covers this stack copies (200, possibly empty).
 *
 * HTTP mapping based on [BookResponse]:
 * - Success → 200 OK
 * - Failure with type == VALIDATION_ERROR → 400 Bad Request
 * - Failure with type == COVER_TOO_LARGE → 413 Payload Too Large (covers only)
 * - Failure with type == EXTERNAL_ERROR → 500 Internal Server Error
 * - No valid token → 401 Unauthorized; a token without the `admin` role → 403 Forbidden
 *
 * @param booksRegistrationService Service for validating and persisting registered books.
 * @param bookCoverService Service for storing uploaded covers.
 */
fun Route.bookRegistrationRoutes(booksRegistrationService: BooksRegistrationService, bookCoverService: BookCoverService) {
    authenticate("auth-jwt") {
        withRoles("admin") {
            post<Register>(RouteConfig::bookRegistrationDoc, handleBookRegistration(booksRegistrationService))
            post<Covers>(RouteConfig::bookCoverUploadDoc, handleCoverUpload(bookCoverService))
            get<CopiedCoverSources>(RouteConfig::copiedCoverSourcesDoc, handleCopiedCoverSources(bookCoverService))
        }
    }
}
