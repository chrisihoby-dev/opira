package org.opira.bookapi.application.adapters.inbound.collection.router

import io.github.smiley4.ktoropenapi.config.RouteConfig
import io.github.smiley4.ktoropenapi.resources.post
import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import org.opira.bookapi.application.adapters.inbound.collection.handler.handleCollectedBooksIntegration
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.bookapi.application.adapters.inbound.routers.openapidocs.collectedBooksIntegrationDoc
import org.opira.common.ktor.plugins.withRoles
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration

/**
 * Registers book processing endpoints backed by [IntegrationProcessService].
 *
 * All routes are protected with the `auth-jwt` scheme and require 'admin' role.
 *
 * Endpoints:
 * - POST `/process/collected-books` with query parameter `source` and body [List] of [org.opira.common.dtos.CollectedBookDto] →
 *   triggers integration for collected books. Responds with an [org.opira.bookapi.application.adapters.inbound.collection.service.dtos.IntegrationProcessReport].
 *
 * Returns 200 OK with the execution report, or 503 when the valid books could not be saved and the batch must be sent again.
 *
 * @param integrationProcessService Service orchestrating the processing and validation of raw collected books.
 */
fun Route.bookProcessingRoutes(integrationProcessService: IntegrationProcessService) {
    authenticate("auth-jwt") {
        withRoles("admin") {
            post<CollectedBooksIntegration>(
                RouteConfig::collectedBooksIntegrationDoc,
                handleCollectedBooksIntegration(integrationProcessService)
            )
        }
    }
}
