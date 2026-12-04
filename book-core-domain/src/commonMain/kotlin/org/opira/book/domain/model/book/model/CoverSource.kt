package org.opira.book.domain.model.book.model

/**
 * A catalogue whose covers the stack may copy into its own storage, recognised by the host its cover links point to.
 *
 * Each source has its own terms about copying its covers, so copying is switched on per source by whoever runs the
 * stack, and is off for all of them by default.
 *
 * @property host the cover links' host; its subdomains belong to the same source.
 */
enum class CoverSource(val host: String) {
    GUTENBERG("gutenberg.org"),
    OPEN_LIBRARY("covers.openlibrary.org"),
    GOOGLE_BOOKS("books.google.com"),
    BOOKS_TO_SCRAPE("books.toscrape.com"),
}

/**
 * The source of the cover at [link], or null when the link is not an http(s) link to one of the [CoverSource] hosts.
 *
 * The host is read up to the first `/`, `?` or `#`, without its port and in lowercase. A link carrying user
 * information (`@`) belongs to no source, since which host it reaches is easy to disguise there.
 */
fun coverSourceOf(link: String): CoverSource? {
    val text = link.trim()
    val scheme = text.substringBefore("://", missingDelimiterValue = "").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val authority = text.substringAfter("://").takeWhile { it !in AUTHORITY_ENDS }
    if ('@' in authority) return null
    val host = authority.substringBefore(':').lowercase()
    return CoverSource.entries.firstOrNull { host == it.host || host.endsWith(".${it.host}") }
}

private const val AUTHORITY_ENDS = "/?#"
