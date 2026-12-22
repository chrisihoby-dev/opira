package org.opira.scrapapi.scraper.adapters.outbound.shared

import arrow.core.raise.catch
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.common.dtos.ACCESS_REFUSED_ERROR_PREFIX
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.dtos.CollectedBookDto.ApiBook
import org.opira.common.dtos.CollectedBookDto.Error
import org.opira.common.dtos.CollectedBookDto.ScrapedBook
import org.opira.common.dtos.IntegrationProcessReport
import org.opira.common.routes.BookProcessing.CollectedBooksIntegration
import org.slf4j.LoggerFactory

private val ScrapLogger = LoggerFactory.getLogger("ScrapedBookCollector")
typealias IntegrationPostAction = suspend HttpClient.(List<CollectedBookDto>) -> IntegrationProcessReport

/**
 * Posts a batch to the book API's integration endpoint for a [source] (`API` or `SCRAP`).
 *
 * `expectSuccess` turns every refusal into an error. Without it the JSON body of a 401 would be read as a report: each of
 * its fields has a default, so it would say "no error", and the books would be taken for saved.
 */
fun integrationPost(source: String): IntegrationPostAction = { dtos ->
    post(CollectedBooksIntegration(source = source)) {
        expectSuccess = true
        contentType(ContentType.Application.Json)
        setBody(dtos)
    }.body()
}

/**
 * Adapter responsible for sending scraped items (both successes and failures)
 * to the central Book Integration API.
 *
 * This ensures that any errors encountered during the scraping phase (e.g., refused pages,
 * parsing issues) are correctly registered and observable in the main database.
 */
class CollectedBookCollector(
    val authenticatedClient: HttpClient,
    val executeIntegrationPost: IntegrationPostAction
) : CollectedBookStorer {

    /**
     * Converts domain ADT items to DTOs and sends them to the integration API. A failure never leaves this class: the
     * batch is answered as [StoreOutcome.NotStored], for the caller to collect it again.
     */
    override suspend fun invoke(collectedBooks: List<CollectedBookInfos>): StoreOutcome =
        catch({
            val report = authenticatedClient.executeIntegrationPost(collectedBooks.map(::convertToCollectedBookDto))
            ScrapLogger.info("Integration response: $report")
            StoreOutcome.Stored(
                ProcessReportModel(
                    bookProcessedCount = report.bookProcessedCount,
                    bookProcessSuccessCount = report.bookProcessSuccessCount,
                    bookProcessFailureCount = report.bookProcessFailureCount,
                    externalErrorsCount = report.externalErrorsCount
                )
            )
        }) { error ->
            ScrapLogger.error("Failed to send ${collectedBooks.size} items to integration API: ${error.message}", error)
            StoreOutcome.NotStored(notStoredReason(error))
        }
}

/** Shown to the user, so it names no internal address: the full error is in the log. */
private fun notStoredReason(error: Throwable): String = when (error) {
    is ResponseException -> "the book service refused them (HTTP ${error.response.status.value})"
    else -> "the call to the book service failed (${error::class.simpleName})"
}

/**
 * Maps a [CollectedBookInfos] item into a [CollectedBookDto] for network transport.
 *
 * Supports all variants of the ADT to ensure that errors are propagated accurately:
 * - [CollectedBook]: standard successful scrape.
 * - [AccessRefusedError]: the source refused or deferred the page (HTTP 403, open circuit breaker).
 * - [BookPageError]: triggered by parsing/extraction failures on a specific page.
 * - [CollectionProcessError]: general process failure without a specific page URL.
 */
fun convertToCollectedBookDto(info: CollectedBookInfos): CollectedBookDto =
    when (info) {
        is CollectedBook -> {
            when (val bookInfo = info.bookInfo) {
                is ScrapedBookInfo -> ScrapedBook(
                    id = bookInfo.id,
                    collectedBy = bookInfo.collectedBy,
                    title = bookInfo.title,
                    price = bookInfo.price,
                    cover = bookInfo.cover,
                    category = bookInfo.category,
                    detailUrl = bookInfo.detailUrl,
                    description = bookInfo.description,
                    isbn = bookInfo.isbn,
                    authors = bookInfo.authors,
                    publishedDate = bookInfo.publishedDate,
                    pageCount = bookInfo.pageCount,
                    language = bookInfo.language,
                    downloadLinks = bookInfo.downloadLinks,
                )
                is ApiBookInfo -> ApiBook(
                    id = bookInfo.id,
                    collectedBy = bookInfo.collectedBy,
                    title = bookInfo.title,
                    price = bookInfo.price,
                    cover = bookInfo.cover,
                    category = bookInfo.category,
                    detailUrl = bookInfo.detailUrl,
                    description = bookInfo.description,
                    isbn = bookInfo.isbn,
                    authors = bookInfo.authors,
                    publishedDate = bookInfo.publishedDate,
                    pageCount = bookInfo.pageCount,
                    language = bookInfo.language,
                    previewLink = bookInfo.previewLink,
                    downloadLinks = bookInfo.downloadLinks,
                    fieldOrigins = bookInfo.provenance.entries
                        .associate { (field, provenance) -> field.key to provenance.origin.name }
                        .takeIf { it.isNotEmpty() },
                    fieldSources = bookInfo.provenance.entries
                        .mapNotNull { (field, provenance) -> provenance.source?.let { field.key to it } }
                        .toMap()
                        .takeIf { it.isNotEmpty() },
                )
            }
        }
        is AccessRefusedError -> Error(
            id = info.pageUrl ?: "UNKNOWN_URL",
            detailUrl = info.pageUrl,
            errorMessage = "$ACCESS_REFUSED_ERROR_PREFIX${info.error}"
        )
        is BookPageError -> Error(
            id = info.pageUrl,
            detailUrl = info.pageUrl,
            errorMessage = "Page error: ${info.error}"
        )
        is CollectionProcessError -> Error(
            id = "PROCESS_ERROR",
            errorMessage = "Process error: ${info.error}"
        )
    }
