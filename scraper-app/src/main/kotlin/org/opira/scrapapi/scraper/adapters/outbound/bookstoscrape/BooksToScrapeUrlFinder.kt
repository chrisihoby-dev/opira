package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import org.opira.book.domain.model.book.scraped.RouteInfos
import org.opira.book.domain.model.book.scraped.ScrapingException
import org.opira.book.domain.model.book.scraped.ScrapingException.AccessRefusedException
import org.opira.book.domain.model.book.scraped.ScrapingException.RateLimitException
import org.opira.book.domain.model.book.scraped.ScrapingException.SourceUnavailableException
import org.opira.book.domain.model.book.scraped.ScrapingException.UnknownScrapingException
import org.opira.scrapapi.scraper.adapters.outbound.shared.searchParserLogger
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.BookUrlFinder

/** Books listed on one catalogue page of the site. */
internal const val BOOKS_PER_PAGE = 20

/** Pause between two catalogue pages, to stay a polite visitor of a shared demo site. */
private const val PAGE_DELAY_MS = 500L
private const val FIRST_PAGE = 1

/**
 * Streams the book pages of one category of `books.toscrape.com`, page by page.
 *
 * The site has no search, so the session's search text names a category: an exact match (any letter case) first, then
 * the first category whose name contains it. A blank text walks the whole catalogue. A name that matches no category
 * is normally rejected before the session starts ([createBooksToScrapeTargetCheck]); here it yields nothing.
 *
 * Resuming from [startIndex] opens the page that holds that book and skips the books before it.
 */
context(httpClient: HttpClient)
fun createBooksToScrapeUrlFinder(
    selectorsConfig: BooksToScrapeSelectorsConfig = BooksToScrapeSelectorsConfig()
): BookUrlFinder = BookUrlFinder { rootUrl, searchText, startIndex ->
    channelFlow {
        val firstPageUrl = resolveFirstPageUrl(rootUrl, searchText, selectorsConfig)
        if (firstPageUrl == null) {
            searchParserLogger.warn("books.toscrape.com has no category matching '$searchText'; nothing to collect.")
            return@channelFlow
        }

        val position = (startIndex - 1).coerceAtLeast(0)
        var skip = position % BOOKS_PER_PAGE
        var pageUrl: String? = pageUrlOf(firstPageUrl, position / BOOKS_PER_PAGE + FIRST_PAGE)

        while (pageUrl != null) {
            searchParserLogger.info("Fetching books.toscrape.com catalogue page: $pageUrl")
            val document = fetchDocument(pageUrl)
            val batch = document.select(selectorsConfig.bookLinksSelector)
                .map { it.absUrl("href") }
                .filter { it.isNotBlank() }
                .drop(skip)
                .map { RouteInfos.UrlInfosRoute(it) }
            skip = 0
            if (batch.isNotEmpty()) send(batch)

            pageUrl = document.selectFirst(selectorsConfig.nextPageSelector)?.absUrl("href")?.takeIf { it.isNotBlank() }
            if (pageUrl != null) delay(PAGE_DELAY_MS.milliseconds)
        }
    }
}

context(httpClient: HttpClient)
private suspend fun resolveFirstPageUrl(
    rootUrl: String,
    category: String,
    selectorsConfig: BooksToScrapeSelectorsConfig,
): String? {
    val wanted = category.trim()
    return if (wanted.isEmpty()) {
        "${rootUrl.trimEnd('/')}/catalogue/page-1.html"
    } else {
        matchingCategory(fetchCategories(rootUrl, selectorsConfig), wanted)?.url
    }
}

/** A category of the site: its name as the site shows it, and the address of its first page. */
internal data class BooksToScrapeCategory(val name: String, val url: String)

/** The site's categories, read from the side menu of its home page. */
context(httpClient: HttpClient)
internal suspend fun fetchCategories(
    rootUrl: String,
    selectorsConfig: BooksToScrapeSelectorsConfig = BooksToScrapeSelectorsConfig(),
): List<BooksToScrapeCategory> =
    fetchDocument("${rootUrl.trimEnd('/')}/").select(selectorsConfig.categoryLinksSelector)
        .map { BooksToScrapeCategory(it.text().trim(), it.absUrl("href")) }
        .filter { it.name.isNotEmpty() && it.url.isNotEmpty() }

/** The category [wanted] names: an exact match (any letter case) first, then the first name that contains it. */
internal fun matchingCategory(categories: List<BooksToScrapeCategory>, wanted: String): BooksToScrapeCategory? =
    categories.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
        ?: categories.firstOrNull { it.name.contains(wanted, ignoreCase = true) }

/** Page [page] of a listing whose first page is [firstPageUrl] (`…/index.html` or `…/page-1.html`). */
internal fun pageUrlOf(firstPageUrl: String, page: Int): String =
    if (page <= FIRST_PAGE) firstPageUrl else "${firstPageUrl.substringBeforeLast('/')}/page-$page.html"

context(httpClient: HttpClient)
private suspend fun fetchDocument(url: String): Document {
    val response = runCatching { httpClient.get(url) }.getOrElse { error ->
        if (error is CancellationException) throw error
        throw SourceUnavailableException("Network error fetching books.toscrape.com page $url: ${error.message}", error)
    }
    statusFailure(response.status, url)?.let { throw it }
    return Ksoup.parse(response.bodyAsText(), url)
}

/** The domain failure for an unsuccessful catalogue page, or `null` when the page can be read. */
internal fun statusFailure(status: HttpStatusCode, url: String): ScrapingException? = when {
    status == HttpStatusCode.TooManyRequests -> RateLimitException("Rate limited by books.toscrape.com: $url")
    status == HttpStatusCode.Forbidden -> AccessRefusedException("books.toscrape.com refused $url (403)")
    status.value >= HttpStatusCode.InternalServerError.value ->
        SourceUnavailableException("books.toscrape.com server error ${status.value} for $url")
    status.value >= HttpStatusCode.BadRequest.value ->
        UnknownScrapingException("books.toscrape.com answered ${status.value} for $url")
    else -> null
}
