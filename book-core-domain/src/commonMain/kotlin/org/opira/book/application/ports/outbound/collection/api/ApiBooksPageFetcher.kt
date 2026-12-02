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

    /** Non-fatal page error (e.g. invalid page range or malformed item) that allows subsequent pages to proceed. */
    data class PageError(val message: String) : ApiFetchResult

    /** Fatal error that necessitates pausing the session (e.g. rate limit, auth expiration). */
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
