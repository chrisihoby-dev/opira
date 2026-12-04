package org.opira.bookapi.application.adapters.inbound.book.handler

import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.PayloadTooLarge
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import org.opira.book.domain.model.book.model.MAX_COVER_BYTES
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.COVER_TOO_LARGE
import org.opira.bookapi.application.adapters.inbound.book.service.CoverUploadReply
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.common.routes.BookRegistrationRoutes.CopiedCoverSources
import org.opira.common.routes.BookRegistrationRoutes.Covers
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles a cover upload: the body is the image file itself. At most one byte more than [MAX_COVER_BYTES] is read,
 * so a huge body never fills memory; a body that long is then refused as too large by the domain's own check.
 */
fun handleCoverUpload(bookCoverService: BookCoverService): KtorTypedRequestHandlerFn<Covers> = {
    val bytes = call.receiveChannel().readBuffer(MAX_COVER_BYTES + 1L).readByteArray()
    when (val reply = bookCoverService.upload(bytes)) {
        is CoverUploadReply.Saved -> call.respond(OK, reply.response)
        is CoverUploadReply.Failed -> call.respond(reply.failure.type.toCoverStatus(), reply.failure)
    }
}

/** Answers the sources this stack copies covers from (an empty list when copying is off). */
fun handleCopiedCoverSources(bookCoverService: BookCoverService): KtorTypedRequestHandlerFn<CopiedCoverSources> = {
    call.respond(OK, bookCoverService.copiedSources())
}

/** 413 for a file over the limit, 400 for one that is not an image or is empty, 500 when the storage failed. */
internal fun String.toCoverStatus(): HttpStatusCode = when (this) {
    COVER_TOO_LARGE -> PayloadTooLarge
    VALIDATION_ERROR -> BadRequest
    else -> InternalServerError
}
