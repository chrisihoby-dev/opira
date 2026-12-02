package org.opira.book.application.ports.inbound.collection

import org.opira.book.domain.model.book.scraped.CollectedBookInfos

/**
 * Inbound port for collecting book information directly from a list of URLs.
 */
fun interface GetCollectedItemsUseCase {
    /**
     * Scrapes and stores book items from the specified [urls].
     *
     * @param urls Target URLs to crawl and convert.
     * @return List of [CollectedBookInfos] resulting from the collection attempt.
     */
    suspend operator fun invoke(urls: List<String>): List<CollectedBookInfos>
}
