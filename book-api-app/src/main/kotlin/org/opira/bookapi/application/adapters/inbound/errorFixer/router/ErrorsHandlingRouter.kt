package org.opira.bookapi.application.adapters.inbound.errorFixer.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.post
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.errorFixer.handler.proposeBookFixHandler
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.BookErrorFixService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.fixBookErrorsDoc
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.BookErrorsHandlingRoutes.AiFix

/**
 * Registers book error handling endpoints backed by [BookErrorFixService].
 *
 * All routes are protected with the `auth-jwt` scheme and require 'admin' role.
 *
 * Endpoints:
 * - POST `/books/errors/ai-fix` with body [org.opira.common.dtos.BookErrorRequest] → proposes values for the missing mandatory fields (a proposal to review, never stored).
 *
 * Status code policy:
 * - 200 OK with a proposal (possibly partial: see `stillMissing`)
 * - 422 Unprocessable Entity if no value could be proposed (nothing missing, not enough data, or nothing usable)
 * - 404 Not Found if the erroneous book id is unknown
 * - 429 Too Many Requests (with `Retry-After`) if the admin or the whole service is over its usage limit
 * - 500 Internal Server Error if infrastructure error occurs
 *
 * @param bookErrorFixService Service that proposes fixes for erroneous books.
 */
fun Route.bookErrorsHandlingRoutes(bookErrorFixService: BookErrorFixService) {
    authenticate("auth-jwt") {
        withRoles("admin") {
            post<AiFix>(RouteConfig::fixBookErrorsDoc, proposeBookFixHandler(bookErrorFixService))
        }
    }
}
