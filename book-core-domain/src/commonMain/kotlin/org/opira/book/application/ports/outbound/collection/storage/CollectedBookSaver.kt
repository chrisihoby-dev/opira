package org.opira.book.application.ports.outbound.collection.storage

import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook

/**
 * Outbound port for raw persistence of validated [CollectedBook] instances.
 */
fun interface CollectedBookSaver {
    suspend operator fun invoke(collectedBooks: List<CollectedBook>)
}
