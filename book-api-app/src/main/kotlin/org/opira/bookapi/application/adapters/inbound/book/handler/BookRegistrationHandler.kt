package org.opira.bookapi.application.adapters.inbound.book.handler

import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse
import org.opira.common.routes.BookRegistrationRoutes.Register
import org.opira.common.utils.KtorTypedRequestHandlerFn

/**
 * Handles book registration requests by parsing payload and delegating to [BooksRegistrationService].
 */
fun handleBookRegistration(booksRegistrationService: BooksRegistrationService): KtorTypedRequestHandlerFn<Register> =
    {
        val request = call.receive<BookInfosRequest>()
        when (val response = booksRegistrationService.registerBook(request)) {
            is BookResponse.Success -> call.respond(OK, "Book registered successfully.")
            is BookResponse.Failure -> when (response.type) {
                VALIDATION_ERROR -> call.respond(BadRequest, response)
                EXTERNAL_ERROR -> call.respond(InternalServerError, response)
                else -> call.respond(InternalServerError, response)
            }
        }
    }
