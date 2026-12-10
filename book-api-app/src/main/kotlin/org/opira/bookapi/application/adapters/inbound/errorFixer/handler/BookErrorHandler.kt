package org.opira.bookapi.application.adapters.inbound.errorFixer.handler

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.HttpStatusCode.Companion.UnprocessableEntity
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.BookErrorFixService
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NOT_FOUND_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NO_PROPOSAL_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.QUOTA_EXCEEDED_ERROR
import org.opira.common.dtos.AiFixResponse.AiFixFailureResponse
import org.opira.common.dtos.AiFixResponse.AiFixSuccessResponse
import org.opira.common.dtos.BookErrorRequest
import org.opira.common.routes.BookErrorsHandlingRoutes.AiFix
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles requests for a fix proposal for an erroneous book. The usage limits are counted per calling admin.
 */
fun proposeBookFixHandler(bookErrorFixService: BookErrorFixService): KtorTypedRequestHandlerFn<AiFix> = {
    val adminId = call.principal<JWTPrincipal>()?.payload?.subject
    if (adminId == null) {
        call.respond(Unauthorized)
    } else {
        val request = call.receive<BookErrorRequest>()
        when (val response = bookErrorFixService.proposeFix(request, adminId)) {
            is AiFixSuccessResponse -> call.respond(OK, response)
            is AiFixFailureResponse -> {
                response.retryAfterSeconds?.let { seconds -> call.response.header(HttpHeaders.RetryAfter, seconds.toString()) }
                call.respond(response.toHttpStatus(), response)
            }
        }
    }
}

/** 404 for an unknown book id, 422 when no value could be proposed, 429 over a usage limit, 500 for the rest. */
internal fun AiFixFailureResponse.toHttpStatus(): HttpStatusCode = when (failureType) {
    NOT_FOUND_ERROR -> NotFound
    NO_PROPOSAL_ERROR -> UnprocessableEntity
    QUOTA_EXCEEDED_ERROR -> TooManyRequests
    else -> InternalServerError
}
