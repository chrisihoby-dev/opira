package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import arrow.resilience.CircuitBreaker
import arrow.resilience.CircuitBreaker.ExecutionRejected
import arrow.resilience.CircuitBreaker.OpeningStrategy
import arrow.resilience.Schedule
import arrow.resilience.retry
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.UrlToScrapedItemConverter
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.RouteInfos
import org.opira.common.security.isSafePublicUrl
import org.opira.common.utils.scrapedBookId
import org.opira.scrapapi.scraper.adapters.outbound.shared.searchParserLogger
import org.opira.scrapapi.scraper.adapters.outbound.shared.stopOnCancellation

private const val RETRY_MAX_ATTEMPTS = 3L
private const val RETRY_DELAY_MS = 1000L
private const val MAX_FAILURES = 3
private const val RESET_TIMEOUT_SECONDS = 60L
private const val EXPONENTIAL_BACKOFF_FACTOR = 2.0
private const val MAX_RESET_TIMEOUT_SECONDS = 300L

/** A temporary failure of a book page (HTTP 429 or 5xx), worth a retry. */
class TransientBooksToScrapeException(val statusCode: Int, message: String) : Exception(message)

fun createDefaultBooksToScrapeRetrySchedule(
    url: String = "default",
    maxAttempts: Long = RETRY_MAX_ATTEMPTS,
    initialDelayMs: Long = RETRY_DELAY_MS,
): Schedule<Throwable, Long> = Schedule.recurs<Throwable>(maxAttempts)
    .zipLeft(Schedule.exponential<Throwable>(initialDelayMs.milliseconds).jittered())
    .stopOnCancellation()
    .log { error, attempt ->
        searchParserLogger.warn("[BOOKS TO SCRAPE RETRY #${attempt + 1} of $maxAttempts : $url] '${error.message}'. Retrying...")
    }

fun createDefaultBooksToScrapeCircuitBreaker(
    maxFailures: Int = MAX_FAILURES,
    resetTimeoutSeconds: Long = RESET_TIMEOUT_SECONDS,
): CircuitBreaker = CircuitBreaker(
    openingStrategy = OpeningStrategy.Count(maxFailures),
    resetTimeout = resetTimeoutSeconds.seconds,
    exponentialBackoffFactor = EXPONENTIAL_BACKOFF_FACTOR,
    maxResetTimeout = MAX_RESET_TIMEOUT_SECONDS.seconds,
    onOpen = { searchParserLogger.warn("books.toscrape.com circuit breaker OPEN after $maxFailures consecutive failures.") },
    onHalfOpen = { searchParserLogger.info("books.toscrape.com circuit breaker HALF-OPEN (probing the site).") },
    onClosed = { searchParserLogger.info("books.toscrape.com circuit breaker CLOSED (site recovered).") },
)

/**
 * Reads one book page of `books.toscrape.com` into a [BookInfo.ScrapedBookInfo].
 *
 * The site gives a title, a cover, a category and a description, but no author, ISBN, date or language: such records
 * are incomplete on purpose and land in the erroneous-books triage, where the fixer can complete them. Prices and
 * ratings are left out, because the site assigns them at random.
 */
context(httpClient: HttpClient)
fun createBooksToScrapeScopedUrlConverter(
    selectorsConfig: BooksToScrapeSelectorsConfig = BooksToScrapeSelectorsConfig(),
    circuitBreaker: CircuitBreaker = createDefaultBooksToScrapeCircuitBreaker(),
    retryScheduleFactory: (String) -> Schedule<Throwable, *> = { url -> createDefaultBooksToScrapeRetrySchedule(url) }
): ScopedUrlToScrapedItemConverter = ScopedUrlToScrapedItemConverter { scrapItemsInfoFn ->
    val converter = UrlToScrapedItemConverter { routeInfos ->
        val url = when (routeInfos) {
            is RouteInfos.BookInfosRoute -> routeInfos.url
            is RouteInfos.UrlInfosRoute -> routeInfos.url
        }

        if (!isSafePublicUrl(url)) {
            return@UrlToScrapedItemConverter BookPageError("Blocked unsafe or internal URL: $url", url)
        }

        runCatching {
            circuitBreaker.protectOrThrow {
                retryScheduleFactory(url).retry {
                    val response = httpClient.get(url)
                    val status = response.status
                    when {
                        status == HttpStatusCode.TooManyRequests || status.value >= HttpStatusCode.InternalServerError.value ->
                            throw TransientBooksToScrapeException(status.value, "books.toscrape.com returned ${status.value}")
                        status == HttpStatusCode.Forbidden -> AccessRefusedError("books.toscrape.com refused the page (403)", url)
                        status.value >= HttpStatusCode.BadRequest.value ->
                            BookPageError("books.toscrape.com answered ${status.value}", url)
                        else -> CollectedBook(extractBookInfo(Ksoup.parse(response.bodyAsText(), url), url, selectorsConfig))
                    }
                }
            }
        }.getOrElse { exception ->
            if (exception is CancellationException) throw exception
            failureOf(exception, url)
        }
    }

    scrapItemsInfoFn(converter)
}

private fun failureOf(exception: Throwable, url: String): CollectedBookInfos = when (exception) {
    is ExecutionRejected -> {
        searchParserLogger.warn("[CIRCUIT OPEN : $url] books.toscrape.com requests are paused.")
        AccessRefusedError("books.toscrape.com circuit breaker is open; the page is retried later.", url)
    }
    is TransientBooksToScrapeException -> {
        searchParserLogger.error("[BOOKS TO SCRAPE TRANSIENT ERROR EXHAUSTED : $url] ${exception.message}")
        BookPageError(exception.message ?: "Transient books.toscrape.com error", url)
    }
    else -> {
        searchParserLogger.error("[BOOKS TO SCRAPE PARSING ERROR : $url] ${exception.localizedMessage}")
        CollectionProcessError(exception.localizedMessage ?: "Unknown error")
    }
}

internal fun extractBookInfo(
    doc: Document,
    url: String,
    selectorsConfig: BooksToScrapeSelectorsConfig = BooksToScrapeSelectorsConfig(),
): BookInfo.ScrapedBookInfo = BookInfo.ScrapedBookInfo(
    id = scrapedBookId(url),
    title = doc.selectFirst(selectorsConfig.titleSelector)?.text()?.trim()?.takeIf { it.isNotEmpty() },
    price = null,
    cover = doc.selectFirst(selectorsConfig.coverSelector)?.absUrl("src")?.takeIf { it.isNotBlank() },
    category = doc.selectFirst(selectorsConfig.categorySelector)?.text()?.trim()?.takeIf { it.isNotEmpty() },
    detailUrl = url,
    description = doc.selectFirst(selectorsConfig.descriptionSelector)?.text()?.trim()?.takeIf { it.isNotEmpty() },
    isbn = null,
    authors = null,
    publishedDate = null,
    pageCount = null,
    language = null,
    downloadLinks = null,
)
