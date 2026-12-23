package org.opira.scrapapi.scraper.adapters.outbound.google

import arrow.core.raise.catch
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
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.GenericError
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.RateLimitExceeded
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.Unauthorized as FatalUnauthorized
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.PageError
import org.opira.common.utils.jsonConfig
import org.opira.scrapapi.scraper.adapters.outbound.shared.volumeToCollectedBookInfos
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.opira.scrapapi.scraper.adapters.outbound.shared.stopOnCancellation

/** Google reads the key from this header too. In the address, it would be in the log line and the trace of every request. */
private const val API_KEY_HEADER = "X-Goog-Api-Key"

private const val OFFSET = 10
private const val SERVER_ERROR_STATUS = 500
private const val TEXT_DEFAULT_SIZE = 200
private const val API_RETRY_MAX_ATTEMPTS = 3L
private const val INITIAL_RETRY_DELAY_MS = 1500L

private const val DEFAULT_MAX_FAILURES = 5
private const val DEFAULT_RESET_TIMEOUT_SECONDS = 30L
private const val DEFAULT_EXPONENTIAL_BACKOFF_FACTOR = 2.0
private const val DEFAULT_MAX_RESET_TIMEOUT_SECONDS = 30L

private class TransientGoogleApiException(val statusCode: Int, message: String) : Exception(message)

private val googleLogger: Logger = LoggerFactory.getLogger(ResilientGoogleApiBooksPageFetcher::class.java)

fun createDefaultGoogleRetrySchedule(
    maxAttempts: Long = API_RETRY_MAX_ATTEMPTS,
    initialDelayMs: Long = INITIAL_RETRY_DELAY_MS,
    logger: Logger = googleLogger,
): Schedule<Throwable, Long> = Schedule.recurs<Throwable>(maxAttempts)
    .zipLeft(Schedule.exponential<Throwable>(initialDelayMs.milliseconds).jittered())
    .stopOnCancellation()
    .log { error, attempt ->
        val attemptNum = attempt + 1
        logger.warn("Google Books API request failed with transient error: '${error.message}'. Executing retry attempt #$attemptNum of $maxAttempts...")
    }

fun createDefaultGoogleCircuitBreaker(
    maxFailures: Int = DEFAULT_MAX_FAILURES,
    resetTimeoutSeconds: Long = DEFAULT_RESET_TIMEOUT_SECONDS,
    exponentialBackoffFactor: Double = DEFAULT_EXPONENTIAL_BACKOFF_FACTOR,
    maxResetTimeoutSeconds: Long = DEFAULT_MAX_RESET_TIMEOUT_SECONDS
): CircuitBreaker = CircuitBreaker(
    openingStrategy = OpeningStrategy.Count(maxFailures),
    resetTimeout = resetTimeoutSeconds.seconds,
    exponentialBackoffFactor = exponentialBackoffFactor,
    maxResetTimeout = maxResetTimeoutSeconds.seconds,
    onOpen = { googleLogger.warn("Google Books API Circuit Breaker transitioned to OPEN state after reaching $maxFailures consecutive failures. Cooldown reset timeout: ${resetTimeoutSeconds}s.") },
    onHalfOpen = { googleLogger.info("Google Books API Circuit Breaker transitioned to HALF-OPEN state (probing service availability).") },
    onClosed = { googleLogger.info("Google Books API Circuit Breaker transitioned to CLOSED state (service recovered).") },
    onRejected = { googleLogger.warn("Google Books API request rejected immediately (Circuit is OPEN, fast-failing).") }
)

class ResilientGoogleApiBooksPageFetcher(
    private val url: String,
    private val apiKey: String,
    private val httpClient: HttpClient,
    private val circuitBreaker: CircuitBreaker = createDefaultGoogleCircuitBreaker(),
    private val retrySchedule: Schedule<Throwable, *> = createDefaultGoogleRetrySchedule()
) : ApiBooksPageFetcher {
    private val logger = LoggerFactory.getLogger(ResilientGoogleApiBooksPageFetcher::class.java)

    val hasApiKey: Boolean get() = apiKey.isNotBlank()

    init {
        if (apiKey.isBlank()) {
            logger.warn("Google Books API fetcher initialized without an API key. Google Books API requires an API key for quota allocation; unauthenticated calls are subject to zero-quota limits (HTTP 429).")
        }
    }

    override suspend fun invoke(query: ApiFetchQuery): ApiFetchResult {
        require(query is ApiFetchQuery.LabelValueIndexedQuery) {
            "ResilientGoogleApiBooksPageFetcher requires LabelValueIndexedQuery"
        }
        val pageIndex = query.pageIndex
        require(pageIndex >= 0) { "pageIndex must be non-negative" }
        if (apiKey.isBlank()) {
            logger.warn("Executing Google Books API request for page index $pageIndex without an API key. Unauthenticated requests are subject to strict zero-quota limits (HTTP 429).")
        }
        logger.debug("Fetching books from Google API: searchLabel=${query.searchLabel}, searchValue=${query.searchValue}, pageIndex=$pageIndex")

        val response = catch({ circuitBreaker.protectOrThrow { executeRequestWithRetry(query) } }) { error ->
            return handleFailure(error, pageIndex)
        }
        return handleHttpResponse(response, pageIndex)
    }

    private suspend fun executeRequestWithRetry(query: ApiFetchQuery.LabelValueIndexedQuery): HttpResponse = retrySchedule.retry {
        val response = httpClient.get(url) {
            expectSuccess = false
            if (apiKey.isNotBlank()) {
                header(API_KEY_HEADER, apiKey)
            }
            url {
                parameters.append("q", "${query.searchLabel}:${query.searchValue}")
                parameters.append("maxResults", "10")
                parameters.append("printType", "BOOKS")
                parameters.append("projection", "FULL")
                parameters.append("startIndex", (query.pageIndex * OFFSET).toString())
            }
        }

        val status = response.status
        if (status.value >= SERVER_ERROR_STATUS) {
            val errorBody = catch({ response.bodyAsText().take(TEXT_DEFAULT_SIZE) }) { "" }
            throw TransientGoogleApiException(
                status.value,
                "Google API returned transient status: ${status.value}. Body: $errorBody"
            )
        }
        response
    }

    private suspend fun handleHttpResponse(response: HttpResponse, pageIndex: Int): ApiFetchResult {
        val status = response.status
        if (status == OK) {
            val books = response.body<GoogleBooksResponse>().items.orEmpty()
            logger.debug("Received ${books.size} books from Google API for page index $pageIndex")
            return ApiFetchResult.Success(books.map(::volumeToCollectedBookInfos))
        }
        return handleFailedHttpResponse(response, pageIndex)
    }

    private suspend fun handleFailedHttpResponse(response: HttpResponse, pageIndex: Int): ApiFetchResult {
        val status = response.status
        val errorText = catch({ response.bodyAsText() }) { "No body content" }
        val parsedError = catch({
            jsonConfig.decodeFromString<GoogleResponseError>(errorText)
        }) { null }

        val apiMessage = parsedError?.error?.message
        val msg = apiMessage ?: "Status: ${status.value}, Raw: ${errorText.take(TEXT_DEFAULT_SIZE)}"

        return when (status) {
            Unauthorized -> {
                logger.warn("Received 401 Unauthorized from Google API for page index $pageIndex: $msg")
                FatalUnauthorized(msg)
            }

            Forbidden -> {
                logger.warn("Received 403 Forbidden from Google API for page index $pageIndex: $msg")
                RateLimitExceeded(msg)
            }

            TooManyRequests -> {
                logger.warn("Received 429 Too Many Requests from Google API for page index $pageIndex: $msg")
                RateLimitExceeded(msg)
            }

            else -> {
                logger.warn("Received non-successful response from Google API for page index $pageIndex: ${status.value}. $msg")
                PageError(msg)
            }
        }
    }

    /**
     * No answer after the retries: Google is down or too slow, not the page wrong, so the session pauses and a resume
     * asks for the page again. The message is shown to the user and never repeats the error's own text, which can hold
     * the request address.
     */
    private fun handleFailure(error: Throwable, pageIndex: Int): ApiFetchResult {
        if (error is ExecutionRejected) {
            val rejectionMsg = "Google Books API Circuit Breaker is OPEN. Fail-fast active."
            logger.warn("Request rejected by Circuit Breaker at page index $pageIndex: $rejectionMsg")
            return RateLimitExceeded(rejectionMsg)
        }

        logger.error("All $API_RETRY_MAX_ATTEMPTS retry attempts exhausted for Google API request at page index $pageIndex: ${error.message}", error)
        return when (error) {
            is TransientGoogleApiException -> GenericError("Google Books kept failing (${error.statusCode})")
            is HttpRequestTimeoutException, is SocketTimeoutException, is ConnectTimeoutException ->
                GenericError("Google Books did not answer in time")
            else -> GenericError("Google Books could not be reached (${error::class.simpleName})")
        }
    }
}
