package org.opira.common.ktor

import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.defaultExceptionStatusCode
import io.ktor.server.engine.logError
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import kotlin.coroutines.cancellation.CancellationException
import org.opira.common.adapters.outbound.user.dtos.ApiError

private const val UNHANDLED_ERROR_MESSAGE = "Something went wrong on the server. Try again later."

/**
 * Answers an error no route handled with a fixed text and logs it. Ktor alone answers it with the message of the exception,
 * and a database error names the internal server. The errors Ktor gives a status of their own (a request it cannot read, an
 * unknown page) are left to it.
 */
internal fun Application.hideUnhandledErrors() {
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            if (cause is CancellationException || defaultExceptionStatusCode(cause) != null) throw cause
            logError(call, cause)
            call.respond(InternalServerError, ApiError(InternalServerError.value, listOf(UNHANDLED_ERROR_MESSAGE)))
        }
    }
}
