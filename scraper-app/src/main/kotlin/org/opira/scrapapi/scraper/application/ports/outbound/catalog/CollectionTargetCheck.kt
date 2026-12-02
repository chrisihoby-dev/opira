package org.opira.scrapapi.scraper.application.ports.outbound.catalog

import org.opira.book.application.ports.inbound.collection.CollectionTarget

/**
 * Checks, before a session is created, that the source can serve [CollectionTarget]: for example that the category a
 * session names exists. Returns why it cannot, in words the user can act on, or `null` when it can (or when the check
 * itself could not be made: the session then starts and meets the source's real answer).
 */
fun interface CollectionTargetCheck {
    suspend operator fun invoke(target: CollectionTarget): String?
}
