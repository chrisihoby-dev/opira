package org.opira.bookapi.application.adapters.inbound.collection.handler

import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.book.application.ports.inbound.collection.IntegrationOutcome
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.toIntegrationProcessReport
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles requests to integrate collected books into the database. A batch whose books could not be saved is refused with
 * a 503: the collection engines then put it back in the queue and pause, instead of taking its books for saved.
 */
fun handleCollectedBooksIntegration(
    integrationProcessService: IntegrationProcessService
): KtorTypedRequestHandlerFn<CollectedBooksIntegration> =
    { requestParam ->
        val source = requestParam.source
        val payload = call.receive<List<CollectedBookDto>>()
        when (val outcome = integrationProcessService.triggerCollectedBooksProcess(source, payload)) {
            is IntegrationOutcome.Integrated -> call.respond(OK, outcome.report.toIntegrationProcessReport())
            IntegrationOutcome.NotSaved -> call.respond(
                ServiceUnavailable,
                ApiError(ServiceUnavailable.value, listOf("The books could not be saved. Send the batch again."))
            )
        }
    }
