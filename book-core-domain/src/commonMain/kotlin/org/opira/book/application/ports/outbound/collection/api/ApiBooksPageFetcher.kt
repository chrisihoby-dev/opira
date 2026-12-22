package org.opira.book.application.ports.outbound.collection.api

import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook

/**
 * Result of attempting to fetch and map a single page of books from an external API.
 */
sealed interface ApiFetchResult {
    /**
     * Page was fetched successfully with a list of books.
     *
     * [isLastPage] is true when the source itself says no page follows (for example Gutendex's `next` is null): the
     * engine then queues no further page, instead of asking for pages that do not exist. Sources that cannot tell keep
     * the default, and the engine stops at the first empty page.
     */
    data class Success(val books: List<CollectedBook>, val isLastPage: Boolean = false) : ApiFetchResult

    /**
     * This page cannot be read, and asking again would not help (e.g. the source calls the request invalid). The engine
     * marks it failed, goes on with the pages after it and ends the session PARTIALLY_COMPLETED. A source that is down or
     * too slow is a [FatalError] instead: the session pauses, and a resume asks for the page again.
     */
    data class PageError(val message: String) : ApiFetchResult

    /** Fatal error that necessitates pausing the session (e.g. rate limit, auth expiration, source unavailable). */
    sealed interface FatalError : ApiFetchResult {
        val message: String

        data class GenericError(override val message: String) : FatalError
        data class RateLimitExceeded(override val message: String) : FatalError
        data class Unauthorized(override val message: String) : FatalError
    }
}

/**
 * Outbound port for fetching an individual page of books from an external API provider.
 */
fun interface ApiBooksPageFetcher {
    suspend operator fun invoke(query: ApiFetchQuery): ApiFetchResult
}
