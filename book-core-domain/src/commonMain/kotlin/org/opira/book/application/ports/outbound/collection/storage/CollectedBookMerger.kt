package org.opira.book.application.ports.outbound.collection.storage

import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook

/**
 * Outbound port for saving books as they were collected, before their validation: one record per source and book id.
 *
 * The same page can be collected again, and an implementation must then merge it into the stored record:
 * - a value that is present replaces the stored one;
 * - an absent value (null, a blank text, an empty list or map) never erases a stored one, because a page the source
 *   only half served must not destroy what an earlier collection found;
 * - the date of the first collection and the user who started it are kept.
 *
 * Several workers can save the same page at once, so each record is merged in one atomic write, never read, changed
 * and written back.
 */
fun interface CollectedBookMerger {
    suspend operator fun invoke(collectedBooks: List<CollectedBook>)
}
