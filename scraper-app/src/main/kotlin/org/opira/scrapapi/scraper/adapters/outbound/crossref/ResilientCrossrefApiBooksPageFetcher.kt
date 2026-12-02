package org.opira.scrapapi.scraper.adapters.outbound.crossref

import arrow.resilience.CircuitBreaker
import arrow.resilience.CircuitBreaker.ExecutionRejected
import arrow.resilience.CircuitBreaker.OpeningStrategy
import arrow.resilience.Schedule
import arrow.resilience.retry
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.GenericError
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.RateLimitExceeded
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.PageError
import org.opira.scrapapi.scraper.adapters.outbound.shared.stopOnCancellation
import org.slf4j.Logger
import org.slf4j.LoggerFactory

private const val RETRY_MAX_ATTEMPTS = 2L
private const val RETRY_INITIAL_DELAY_MS = 2_000L
private const val CIRCUIT_MAX_FAILURES = 3
private const val CIRCUIT_RESET_TIMEOUT_SECONDS = 60L
private const val CIRCUIT_BACKOFF_FACTOR = 2.0
private const val CIRCUIT_MAX_RESET_TIMEOUT_SECONDS = 600L

/** Books per page (Crossref's default). */
internal const val CROSSREF_ROWS = 20

/** Crossref refuses an `offset` of 10,000 or more (it answers 400; checked 2026-12-02): deeper results need cursors. */
internal const val CROSSREF_OFFSET_LIMIT = 10_000

/** Only the fields the mapper reads. Crossref's `select` offers no `language`, and abstracts are left out on purpose. */
private const val SELECTED_FIELDS = "DOI,title,author,ISBN,published,subject"
private const val BOOKS_ONLY = "type:book"

private val crossrefLogger: Logger = LoggerFactory.getLogger(ResilientCrossrefApiBooksPageFetcher::class.java)

/** A temporary failure (HTTP 429 or 5xx), worth a retry. */
private class TransientCrossrefException(val statusCode: Int, message: String) : Exception(message)

fun createDefaultCrossrefRetrySchedule(
    maxAttempts: Long = RETRY_MAX_ATTEMPTS,
    initialDelayMs: Long = RETRY_INITIAL_DELAY_MS,
): Schedule<Throwable, Long> = Schedule.recurs<Throwable>(maxAttempts)
    .zipLeft(Schedule.exponential<Throwable>(initialDelayMs.milliseconds).jittered())
    .stopOnCancellation()
    .log { error, attempt ->
        crossrefLogger.warn("Crossref request failed: '${error.message}'. Retry #${attempt + 1} of $maxAttempts...")
    }

fun createDefaultCrossrefCircuitBreaker(
    maxFailures: Int = CIRCUIT_MAX_FAILURES,
    resetTimeoutSeconds: Long = CIRCUIT_RESET_TIMEOUT_SECONDS,
): CircuitBreaker = CircuitBreaker(
    openingStrategy = OpeningStrategy.Count(maxFailures),
    resetTimeout = resetTimeoutSeconds.seconds,
    exponentialBackoffFactor = CIRCUIT_BACKOFF_FACTOR,
    maxResetTimeout = CIRCUIT_MAX_RESET_TIMEOUT_SECONDS.seconds,
    onOpen = { crossrefLogger.warn("Crossref circuit breaker OPEN after $maxFailures consecutive failures.") },
    onHalfOpen = { crossrefLogger.info("Crossref circuit breaker HALF-OPEN (probing the service).") },
    onClosed = { crossrefLogger.info("Crossref circuit breaker CLOSED (service recovered).") },
)

/**
 * Fetches one page of books registered with Crossref (`api.crossref.org/works`, the open metadata of DOIs), searched by
 * title, author and other bibliographic text.
 *
 * - Anonymous use is Crossref's public pool: one query at a time, one per second. The pace is set where the session is
 *   created (the request DTO); a 429 that outlasts the retries pauses the session so it can be resumed.
 * - Paging is by `offset` from the engine's page index. Crossref recommends cursors for deep paging, but a cursor only
 *   comes with the previous page, which the engine's independent page indexes cannot carry; offsets stop at
 *   [CROSSREF_OFFSET_LIMIT], so a search is cut there.
 * - The host comes from configuration only and the search text is an encoded query value, so no SSRF check is needed
 *   (guideline 06, section 4, item 3).
 */
class ResilientCrossrefApiBooksPageFetcher(
    private val url: String,
    private val httpClient: HttpClient,
    private val circuitBreaker: CircuitBreaker = createDefaultCrossrefCircuitBreaker(),
    private val retrySchedule: Schedule<Throwable, *> = createDefaultCrossrefRetrySchedule(),
) : ApiBooksPageFetcher {

    override suspend fun invoke(query: ApiFetchQuery): ApiFetchResult {
        require(query is ApiFetchQuery.SimpleIndexedQuery) { "Crossref is searched with a SimpleIndexedQuery" }
        val offset = query.pageIndex * CROSSREF_ROWS
        if (offset >= CROSSREF_OFFSET_LIMIT) return ApiFetchResult.Success(emptyList(), isLastPage = true)
        return runCatching {
            circuitBreaker.protectOrThrow { requestWithRetry(query.query, offset) }
        }.fold(
            onSuccess = { response -> resultOf(response, offset) },
            onFailure = { error -> failureOf(error, query.pageIndex) },
        )
    }

    private suspend fun requestWithRetry(text: String, offset: Int): HttpResponse = retrySchedule.retry {
        val response = httpClient.get(url) {
            url {
                parameters.append("query.bibliographic", text)
                parameters.append("filter", BOOKS_ONLY)
                parameters.append("select", SELECTED_FIELDS)
                parameters.append("rows", CROSSREF_ROWS.toString())
                parameters.append("offset", offset.toString())
            }
        }
        val status = response.status
        if (status == HttpStatusCode.TooManyRequests || status.value >= HttpStatusCode.InternalServerError.value) {
            throw TransientCrossrefException(status.value, "Crossref returned ${status.value}")
        }
        response
    }

    private suspend fun resultOf(response: HttpResponse, offset: Int): ApiFetchResult = when (val status = response.status) {
        HttpStatusCode.OK -> {
            val page = response.body<CrossrefAnswer>().message
            val books = page.items.map(::crossrefWorkToCollectedBook)
            crossrefLogger.debug("Crossref offset $offset: ${page.items.size} of ${page.totalResults} results")
            ApiFetchResult.Success(books, isLastPage = isLastPage(offset, page))
        }
        HttpStatusCode.NotFound -> ApiFetchResult.Success(emptyList(), isLastPage = true)
        HttpStatusCode.Forbidden -> RateLimitExceeded("Crossref refused the request (403)")
        else -> PageError("Crossref answered ${status.value} at offset $offset")
    }

    /** The last page is short, or reaches the total or the offset limit. */
    private fun isLastPage(offset: Int, page: CrossrefPage): Boolean =
        page.items.size < CROSSREF_ROWS || offset + CROSSREF_ROWS >= minOf(page.totalResults, CROSSREF_OFFSET_LIMIT)

    private fun failureOf(error: Throwable, pageIndex: Int): ApiFetchResult {
        if (error is CancellationException) throw error
        return when (error) {
            is ExecutionRejected -> RateLimitExceeded("Crossref requests are on hold after repeated failures (circuit breaker open)")
            is TransientCrossrefException ->
                if (error.statusCode == HttpStatusCode.TooManyRequests.value) {
                    RateLimitExceeded("Rate limited by Crossref (429)")
                } else {
                    GenericError("Crossref kept failing (${error.statusCode})")
                }
            is HttpRequestTimeoutException, is SocketTimeoutException, is ConnectTimeoutException -> {
                crossrefLogger.warn("Crossref page index $pageIndex timed out after retries: ${error.message}")
                GenericError("Crossref did not answer in time")
            }
            else -> {
                crossrefLogger.warn("Crossref page index $pageIndex failed after retries: ${error.message}")
                GenericError("Crossref could not be reached (${error.message ?: error::class.simpleName})")
            }
        }
    }
}
