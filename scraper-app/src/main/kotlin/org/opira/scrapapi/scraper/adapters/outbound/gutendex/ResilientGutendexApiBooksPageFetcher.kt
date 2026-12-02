package org.opira.scrapapi.scraper.adapters.outbound.gutendex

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
private const val FIRST_GUTENDEX_PAGE = 1

/** Only public-domain books that can be downloaded as EPUB, which also leaves the audiobooks out. */
private const val PUBLIC_DOMAIN = "false"
private const val DOWNLOADABLE_TEXT_MIME = "application/epub"

private val gutendexLogger: Logger = LoggerFactory.getLogger(ResilientGutendexApiBooksPageFetcher::class.java)

/** A temporary failure (HTTP 429 or 5xx), worth a retry. */
private class TransientGutendexException(val statusCode: Int, message: String) : Exception(message)

fun createDefaultGutendexRetrySchedule(
    maxAttempts: Long = RETRY_MAX_ATTEMPTS,
    initialDelayMs: Long = RETRY_INITIAL_DELAY_MS,
): Schedule<Throwable, Long> = Schedule.recurs<Throwable>(maxAttempts)
    .zipLeft(Schedule.exponential<Throwable>(initialDelayMs.milliseconds).jittered())
    .stopOnCancellation()
    .log { error, attempt ->
        gutendexLogger.warn("Gutendex request failed: '${error.message}'. Retry #${attempt + 1} of $maxAttempts...")
    }

fun createDefaultGutendexCircuitBreaker(
    maxFailures: Int = CIRCUIT_MAX_FAILURES,
    resetTimeoutSeconds: Long = CIRCUIT_RESET_TIMEOUT_SECONDS,
): CircuitBreaker = CircuitBreaker(
    openingStrategy = OpeningStrategy.Count(maxFailures),
    resetTimeout = resetTimeoutSeconds.seconds,
    exponentialBackoffFactor = CIRCUIT_BACKOFF_FACTOR,
    maxResetTimeout = CIRCUIT_MAX_RESET_TIMEOUT_SECONDS.seconds,
    onOpen = { gutendexLogger.warn("Gutendex circuit breaker OPEN after $maxFailures consecutive failures.") },
    onHalfOpen = { gutendexLogger.info("Gutendex circuit breaker HALF-OPEN (probing the service).") },
    onClosed = { gutendexLogger.info("Gutendex circuit breaker CLOSED (service recovered).") },
)

/**
 * Fetches one page of Project Gutenberg books from Gutendex (`gutendex.com`, a volunteer-run JSON API over the
 * Gutenberg catalogue).
 *
 * Gutendex answers popular queries fast and others slowly, and does not answer some VPNs at all. A page that keeps
 * failing is a fatal error, so the session pauses and can be resumed later, instead of its books being recorded as bad
 * data.
 *
 * Gutendex says which page is the last (`next` is null), so the engine does not ask for pages that do not exist (it
 * answers those with a 404, after about 100 s). A 404 is still treated as an empty last page.
 */
class ResilientGutendexApiBooksPageFetcher(
    private val url: String,
    private val httpClient: HttpClient,
    private val circuitBreaker: CircuitBreaker = createDefaultGutendexCircuitBreaker(),
    private val retrySchedule: Schedule<Throwable, *> = createDefaultGutendexRetrySchedule(),
) : ApiBooksPageFetcher {

    override suspend fun invoke(query: ApiFetchQuery): ApiFetchResult {
        require(query is ApiFetchQuery.SimpleIndexedQuery) { "Gutendex is searched with a SimpleIndexedQuery" }
        return runCatching {
            circuitBreaker.protectOrThrow { requestWithRetry(query) }
        }.fold(
            onSuccess = { response -> resultOf(response, query.pageIndex) },
            onFailure = { error -> failureOf(error, query.pageIndex) },
        )
    }

    private suspend fun requestWithRetry(query: ApiFetchQuery.SimpleIndexedQuery): HttpResponse = retrySchedule.retry {
        val response = httpClient.get(url) {
            url {
                parameters.append("search", query.query)
                parameters.append("copyright", PUBLIC_DOMAIN)
                parameters.append("mime_type", DOWNLOADABLE_TEXT_MIME)
                parameters.append("page", (query.pageIndex + FIRST_GUTENDEX_PAGE).toString())
            }
        }
        val status = response.status
        if (status == HttpStatusCode.TooManyRequests || status.value >= HttpStatusCode.InternalServerError.value) {
            throw TransientGutendexException(status.value, "Gutendex returned ${status.value}")
        }
        response
    }

    private suspend fun resultOf(response: HttpResponse, pageIndex: Int): ApiFetchResult = when (val status = response.status) {
        HttpStatusCode.OK -> {
            val page = response.body<GutendexPage>()
            val books = page.results.filter { it.isPublicDomainText() }.map(::gutendexBookToCollectedBook)
            gutendexLogger.debug("Gutendex page index $pageIndex: ${page.results.size} results, ${books.size} kept")
            ApiFetchResult.Success(books, isLastPage = page.next == null)
        }
        HttpStatusCode.NotFound -> ApiFetchResult.Success(emptyList(), isLastPage = true)
        HttpStatusCode.Forbidden -> RateLimitExceeded("Gutendex refused the request (403)")
        else -> PageError("Gutendex answered ${status.value} for page index $pageIndex")
    }

    private fun failureOf(error: Throwable, pageIndex: Int): ApiFetchResult {
        if (error is CancellationException) throw error
        return when (error) {
            is ExecutionRejected -> RateLimitExceeded("Gutendex requests are on hold after repeated failures (circuit breaker open)")
            is TransientGutendexException ->
                if (error.statusCode == HttpStatusCode.TooManyRequests.value) {
                    RateLimitExceeded("Rate limited by Gutendex (429)")
                } else {
                    GenericError("Gutendex kept failing (${error.statusCode})")
                }
            is HttpRequestTimeoutException, is SocketTimeoutException, is ConnectTimeoutException -> {
                gutendexLogger.warn("Gutendex page index $pageIndex timed out after retries: ${error.message}")
                GenericError("Gutendex did not answer in time")
            }
            else -> {
                gutendexLogger.warn("Gutendex page index $pageIndex failed after retries: ${error.message}")
                GenericError("Gutendex could not be reached (${error.message ?: error::class.simpleName})")
            }
        }
    }
}
