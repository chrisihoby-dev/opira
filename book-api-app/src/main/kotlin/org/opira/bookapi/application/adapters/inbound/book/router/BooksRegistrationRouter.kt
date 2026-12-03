package org.opira.bookapi.application.adapters.inbound.book.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.post
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.book.handler.handleBookRegistration
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.bookRegistrationDoc
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.BookRegistrationRoutes.Register

/**
 * Registers the Book Registration endpoint backed by [BooksRegistrationService].
 *
 * Endpoint (signed-in admins only, like every route that writes to the catalog):
 * - POST `/books/register` with body [BookInfosRequest] → validates and registers a single book.
 *
 * HTTP mapping based on [BookResponse]:
 * - Success → 200 OK
 * - Failure with type == VALIDATION_ERROR → 400 Bad Request
 * - Failure with type == EXTERNAL_ERROR → 500 Internal Server Error
 * - No valid token → 401 Unauthorized; a token without the `admin` role → 403 Forbidden
 *
 * @param booksRegistrationService Service for validating and persisting registered books.
 */
fun Route.bookRegistrationRoutes(booksRegistrationService: BooksRegistrationService) {
    authenticate("auth-jwt") {
        withRoles("admin") {
            post<Register>(RouteConfig::bookRegistrationDoc, handleBookRegistration(booksRegistrationService))
        }
    }
}
