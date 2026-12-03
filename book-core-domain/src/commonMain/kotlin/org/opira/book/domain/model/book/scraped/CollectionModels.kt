package org.opira.book.domain.model.book.scraped

import kotlin.time.Instant

enum class CollectionSessionStatus {
    PENDING,
    HARVESTING,
    HARVESTED,
    IN_PROGRESS,
    PAUSED,
    COMPLETED,
    PARTIALLY_COMPLETED,
    FAILED
}

enum class CollectionType {
    SCRAPE,
    API
}

enum class DataSource {
    BOOKS_TO_SCRAPE,
    GUTENBERG,
    GOOGLE_BOOKS,
    CROSSREF
}

enum class QueuedItemStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED
}

sealed interface CollectionSession {
    val id: String
    val initiatedBy: String
    val status: CollectionSessionStatus
    val startedAt: Instant
    val endedAt: Instant?
    val totalHarvested: Int
    val totalScraped: Int
    val totalSuccess: Int
    val totalFailure: Int
    val externalErrors: Int
    val isHarvestingComplete: Boolean

    val pauseReason: String?
    val harvestError: String?

    /** Build identity (git SHA, with `(dirty)` for uncommitted changes) of the worker that last ran this session. */
    val build: String?

    sealed interface WebScrape : CollectionSession {
        val concurrency: Int
        val delayMs: Long
        val dataSource: DataSource

        data class SearchSession(
            override val id: String,
            override val initiatedBy: String,
            val searchQuery: String?,
            override val dataSource: DataSource,
            override val concurrency: Int,
            override val delayMs: Long,
            override val status: CollectionSessionStatus,
            override val startedAt: Instant,
            override val endedAt: Instant?,
            override val totalHarvested: Int,
            override val totalScraped: Int,
            override val totalSuccess: Int,
            override val totalFailure: Int,
            override val externalErrors: Int,
            override val isHarvestingComplete: Boolean = false,
            override val pauseReason: String? = null,
            override val harvestError: String? = null,
            override val build: String? = null
        ) : WebScrape
    }

    sealed interface ApiCollection : CollectionSession {
        val concurrency: Int
        val delayMs: Long

        data class LabelValueIndexedQuery(
            override val id: String,
            override val initiatedBy: String,
            val searchLabel: String,
            val searchValue: String,
            val dataSource: DataSource,
            override val concurrency: Int,
            override val delayMs: Long,
            override val status: CollectionSessionStatus,
            override val startedAt: Instant,
            override val endedAt: Instant?,
            override val totalHarvested: Int,
            override val totalScraped: Int,
            override val totalSuccess: Int,
            override val totalFailure: Int,
            override val externalErrors: Int,
            override val isHarvestingComplete: Boolean = false,
            override val pauseReason: String? = null,
            override val harvestError: String? = null,
            override val build: String? = null
        ) : ApiCollection

        data class SimpleIndexedQuery(
            override val id: String,
            override val initiatedBy: String,
            val query: String,
            val dataSource: DataSource,
            override val concurrency: Int,
            override val delayMs: Long,
            override val status: CollectionSessionStatus,
            override val startedAt: Instant,
            override val endedAt: Instant?,
            override val totalHarvested: Int,
            override val totalScraped: Int,
            override val totalSuccess: Int,
            override val totalFailure: Int,
            override val externalErrors: Int,
            override val isHarvestingComplete: Boolean = false,
            override val pauseReason: String? = null,
            override val harvestError: String? = null,
            override val build: String? = null
        ) : ApiCollection
    }
}

sealed interface CollectionQueueItem {
    val id: String
    val sessionId: String
    val status: QueuedItemStatus
    val errorMessage: String?

    data class ScrapeUrl(
        override val id: String,
        override val sessionId: String,
        val url: String,
        val ean: String?,
        override val status: QueuedItemStatus,
        override val errorMessage: String?
    ) : CollectionQueueItem

    data class ApiPage(
        override val id: String,
        override val sessionId: String,
        val page: Int,
        override val status: QueuedItemStatus,
        override val errorMessage: String?
    ) : CollectionQueueItem
}

data class CollectionSessionPagedResult(
    val items: List<CollectionSession>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean
)

data class CollectionSessionQuery(
    val page: Int,
    val pageSize: Int,
    val status: CollectionSessionStatus?,
    val type: CollectionType?,
    val dataSource: DataSource?,
    val startDate: String?,
    val endDate: String?,
    val initiatedBy: String? = null
)

/** The statuses from which a session can be paused, by an admin or by the engines. */
val PAUSABLE_STATUSES: Set<CollectionSessionStatus> = setOf(
    CollectionSessionStatus.HARVESTING,
    CollectionSessionStatus.HARVESTED,
    CollectionSessionStatus.IN_PROGRESS
)

val CollectionSession.canPause: Boolean
    get() = status in PAUSABLE_STATUSES

val CollectionSession.canResume: Boolean
    get() = status == CollectionSessionStatus.PAUSED

val CollectionSession.dataSource: DataSource
    get() = when (this) {
        is CollectionSession.WebScrape.SearchSession -> dataSource
        is CollectionSession.ApiCollection.LabelValueIndexedQuery -> dataSource
        is CollectionSession.ApiCollection.SimpleIndexedQuery -> dataSource
    }

