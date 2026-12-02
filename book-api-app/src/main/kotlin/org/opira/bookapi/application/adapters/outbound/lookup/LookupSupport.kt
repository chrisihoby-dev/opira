package org.opira.bookapi.application.adapters.outbound.lookup

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.UserAgent
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import org.opira.common.utils.jsonConfig

private const val HTTP_SUCCESS_FIRST = 200
private const val HTTP_SUCCESS_LAST = 299

/**
 * A lookup source answered with an error status. The message carries the status only: a request URL can hold an API
 * key, so nothing from the request or the client's own exception text may reach a log line or a warning.
 */
internal class LookupHttpException(val status: Int) : Exception("HTTP $status")

/** Reads a successful JSON body as [T]; 404 means "no such record" (`null`); any other status is a failure. */
internal suspend inline fun <reified T> HttpResponse.decodeOrNull(): T? = when {
    status == HttpStatusCode.NotFound -> null
    status.value in HTTP_SUCCESS_FIRST..HTTP_SUCCESS_LAST -> jsonConfig.decodeFromString<T>(bodyAsText())
    else -> throw LookupHttpException(status.value)
}

/** One client (and connection pool) for all lookup sources; the composite closes it with the application. */
internal fun newLookupHttpClient(): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    install(UserAgent) { agent = "Opira/1.0 (book metadata lookup; admin-triggered)" }
}
