package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.canPause
import org.opira.book.domain.model.book.scraped.canResume

fun Instant.toFormattedString(): String {
    val local = this.toLocalDateTime(TimeZone.UTC)
    val dateStr = local.date.toString()
    val timeStr = local.time.toString().substringBefore('.')
    return "$dateStr $timeStr UTC"
}

@Serializable
data class CollectionSessionResponse(
    val id: String,
    val type: CollectionTypeDto,
    val dataSource: DataSourceDto,
    val searchText: String? = null,
    val searchLabel: String? = null,
    val searchValue: String? = null,
    val status: String,
    val startedAt: String,
    val endedAt: String?,
    val totalHarvested: Int,
    val totalScraped: Int,
    val totalSuccess: Int,
    val totalFailure: Int,
    val externalErrors: Int,
    val isHarvestingComplete: Boolean,
    val concurrency: Int? = null,
    val delayMs: Long? = null,
    val pauseReason: String? = null,
    val harvestError: String? = null,
    val build: String? = null,
    val canPause: Boolean = false,
    val canResume: Boolean = false
)

@Serializable
data class CollectionSessionsPagedResponse(
    val items: List<CollectionSessionResponse>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean
)

fun CollectionSession.toResponse(): CollectionSessionResponse = when (this) {
    is CollectionSession.WebScrape.SearchSession -> CollectionSessionResponse(
        id = id,
        type = CollectionTypeDto.SCRAPE,
        dataSource = when (dataSource) {
            DataSource.BOOKS_TO_SCRAPE -> DataSourceDto.BOOKS_TO_SCRAPE
            else -> error("Invalid data source for search session: $dataSource")
        },
        searchText = searchQuery,
        status = status.name,
        startedAt = startedAt.toFormattedString(),
        endedAt = endedAt?.toFormattedString(),
        totalHarvested = totalHarvested,
        totalScraped = totalScraped,
        totalSuccess = totalSuccess,
        totalFailure = totalFailure,
        externalErrors = externalErrors,
        isHarvestingComplete = isHarvestingComplete,
        concurrency = concurrency,
        delayMs = delayMs,
        pauseReason = pauseReason,
        harvestError = harvestError,
        build = build,
        canPause = canPause,
        canResume = canResume
    )
    is CollectionSession.ApiCollection.LabelValueIndexedQuery -> CollectionSessionResponse(
        id = id,
        type = CollectionTypeDto.API,
        dataSource = DataSourceDto.GOOGLE_BOOKS,
        searchLabel = searchLabel,
        searchValue = searchValue,
        status = status.name,
        startedAt = startedAt.toFormattedString(),
        endedAt = endedAt?.toFormattedString(),
        totalHarvested = totalHarvested,
        totalScraped = totalScraped,
        totalSuccess = totalSuccess,
        totalFailure = totalFailure,
        externalErrors = externalErrors,
        isHarvestingComplete = isHarvestingComplete,
        concurrency = concurrency,
        delayMs = delayMs,
        pauseReason = pauseReason,
        harvestError = harvestError,
        build = build,
        canPause = canPause,
        canResume = canResume
    )
    is CollectionSession.ApiCollection.SimpleIndexedQuery -> CollectionSessionResponse(
        id = id,
        type = CollectionTypeDto.API,
        dataSource = when (dataSource) {
            DataSource.GUTENBERG -> DataSourceDto.GUTENBERG
            DataSource.CROSSREF -> DataSourceDto.CROSSREF
            else -> error("Invalid data source for a simple query session: $dataSource")
        },
        searchText = query,
        status = status.name,
        startedAt = startedAt.toFormattedString(),
        endedAt = endedAt?.toFormattedString(),
        totalHarvested = totalHarvested,
        totalScraped = totalScraped,
        totalSuccess = totalSuccess,
        totalFailure = totalFailure,
        externalErrors = externalErrors,
        isHarvestingComplete = isHarvestingComplete,
        concurrency = concurrency,
        delayMs = delayMs,
        pauseReason = pauseReason,
        harvestError = harvestError,
        build = build,
        canPause = canPause,
        canResume = canResume
    )
}

fun CollectionSessionPagedResult.toPagedResponse(): CollectionSessionsPagedResponse =
    CollectionSessionsPagedResponse(
        items = items.map { it.toResponse() },
        currentPage = currentPage,
        pageSize = pageSize,
        totalCount = totalCount,
        totalPages = totalPages,
        hasNext = hasNext,
        hasPrevious = hasPrevious
    )
