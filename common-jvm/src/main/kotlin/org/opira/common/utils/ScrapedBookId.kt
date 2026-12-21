package org.opira.common.utils

import arrow.core.raise.catch
import java.net.URI
import java.util.UUID

/**
 * Stable id of a scraped book: the same page always gives the same id, so scraping it again updates its stored
 * record instead of adding a copy.
 *
 * The id is a name-based UUID of the normalized page (see [normalizedPageKey]), so it keeps the shape of the random
 * ids stored before and no consumer needs to change. It lives here, not in the scraper, because the clean-up of the
 * stored records must compute the very same id.
 */
fun scrapedBookId(detailUrl: String): String =
    UUID.nameUUIDFromBytes(normalizedPageKey(detailUrl).toByteArray(Charsets.UTF_8)).toString()

/**
 * Identity of a page: lower-case host followed by the path, without scheme, port, query, fragment or trailing
 * slash. The path keeps its case, because paths are case-sensitive and two different pages must never merge.
 * Query strings only carry tracking or paging values on the sources scraped today.
 */
fun normalizedPageKey(detailUrl: String): String {
    val trimmed = detailUrl.trim()
    val uri = catch({ URI(trimmed) }) { null }?.takeIf { it.host != null }
    return if (uri != null) {
        uri.host.lowercase() + uri.rawPath.orEmpty().trimEnd('/')
    } else {
        trimmed.substringBefore('#').substringBefore('?').trimEnd('/')
    }
}
