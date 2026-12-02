package org.opira.scrapapi.scraper.adapters.outbound.shared

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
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
import org.slf4j.LoggerFactory

private val ScrapLogger = LoggerFactory.getLogger("ScrapedBookCollector")
typealias IntegrationPostAction = suspend HttpClient.(List<CollectedBookDto>) -> IntegrationProcessReport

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
     * Converts domain ADT items to DTOs and sends them to the integration API.
     */
    override suspend fun invoke(collectedBooks: List<CollectedBookInfos>): ProcessReportModel {
        val dtos = collectedBooks.map(::convertToCollectedBookDto)
        val report = send(dtos)
        ScrapLogger.info("Integration response: $report")
        return ProcessReportModel(
            bookProcessedCount = report.bookProcessedCount,
            bookProcessSuccessCount = report.bookProcessSuccessCount,
            bookProcessFailureCount = report.bookProcessFailureCount,
            externalErrorsCount = report.externalErrorsCount
        )
    }

    /**
     * Executes the HTTP POST request to the integration endpoint.
     */
    suspend fun send(collectedBookDtos: List<CollectedBookDto>): IntegrationProcessReport =
        runCatching {
            authenticatedClient.executeIntegrationPost(collectedBookDtos)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            ScrapLogger.error("Failed to send books to integration API: ${error.message}", error)
            IntegrationProcessReport(
                bookProcessedCount = collectedBookDtos.size,
                bookProcessFailureCount = 0,
                bookProcessSuccessCount = 0,
                externalErrorsCount = collectedBookDtos.size
            )
        }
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
