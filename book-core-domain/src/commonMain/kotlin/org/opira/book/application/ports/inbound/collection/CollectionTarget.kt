package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.scraped.DataSource

const val DEFAULT_CONCURRENCY = 3
const val DEFAULT_DELAY_MS = 0L

/**
 * Represents the target specification used to launch a new book collection session.
 */
sealed interface CollectionTarget {
    val initiatedBy: String

    /**
     * Target parameters for HTML-based web scraping collection sessions.
     */
    sealed interface WebScrape : CollectionTarget {
        val concurrency: Int
        val delayMs: Long
        val dataSource: DataSource

        /**
         * Search-driven web scraping session target.
         */
        data class SearchSession(
            override val initiatedBy: String,
            val searchQuery: String?,
            override val dataSource: DataSource,
            override val concurrency: Int = DEFAULT_CONCURRENCY,
            override val delayMs: Long = DEFAULT_DELAY_MS
        ) : WebScrape
    }

    /**
     * Target parameters for REST/JSON API collection sessions.
     */
    sealed interface ApiCollection : CollectionTarget {
        val concurrency: Int
        val delayMs: Long

        /**
         * Query targeting a key-value label/search pair against an external API.
         */
        data class LabelValueIndexedQuery(
            override val initiatedBy: String,
            val searchLabel: String,
            val searchValue: String,
            val dataSource: DataSource,
            override val concurrency: Int = DEFAULT_CONCURRENCY,
            override val delayMs: Long = DEFAULT_DELAY_MS
        ) : ApiCollection

        /**
         * Query targeting a simple text search query against an external API.
         */
        data class SimpleIndexedQuery(
            override val initiatedBy: String,
            val query: String,
            val dataSource: DataSource,
            override val concurrency: Int = DEFAULT_CONCURRENCY,
            override val delayMs: Long = DEFAULT_DELAY_MS
        ) : ApiCollection
    }
}
