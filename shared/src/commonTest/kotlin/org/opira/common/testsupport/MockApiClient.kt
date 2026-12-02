package org.opira.common.testsupport

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import org.opira.common.module.searchApiJsonConfig

typealias MockHandler = suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData

/**
 * An [HttpClient] configured like the production one (typed resources, the shared JSON configuration) but backed by a
 * [MockEngine], so adapters are exercised through the real request building and response decoding.
 *
 * [expectSuccess] is off like the production client; switch it on to exercise code that reacts to `ClientRequestException`.
 */
fun mockApiClient(expectSuccess: Boolean = false, handler: MockHandler): HttpClient =
    HttpClient(MockEngine(handler)) {
        this.expectSuccess = expectSuccess
        install(Resources)
        install(ContentNegotiation) { json(searchApiJsonConfig) }
    }

/** A JSON answer with the right content type. */
fun MockRequestHandleScope.jsonAnswer(body: String, status: HttpStatusCode = HttpStatusCode.OK): HttpResponseData =
    respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )
