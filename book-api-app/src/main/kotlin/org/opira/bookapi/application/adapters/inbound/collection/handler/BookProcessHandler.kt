package org.opira.bookapi.application.adapters.inbound.collection.handler

import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles requests to integrate collected books into the database.
 */
fun handleCollectedBooksIntegration(
    integrationProcessService: IntegrationProcessService
): KtorTypedRequestHandlerFn<CollectedBooksIntegration> =
    { requestParam ->
        val source = requestParam.source
        val payload = call.receive<List<CollectedBookDto>>()
        val processReport = integrationProcessService.triggerCollectedBooksProcess(source, payload)
        call.respond(message = processReport, status = OK)
    }
