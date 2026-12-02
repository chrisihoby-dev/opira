package org.opira.scrapapi.scraper.adapters.outbound.crossref

import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.common.utils.scrapedBookId

private const val DOI_RESOLVER_URL = "https://doi.org"
private const val ISBN_13_LENGTH = 13
private const val MAX_CATEGORIES = 5
private const val DATE_PART_WIDTH = 2

/**
 * Maps a Crossref work to a collected API book.
 *
 * - The book's page is its DOI link, and the id comes from it (`scrapedBookId`), so collecting a book again updates its
 *   record. DOIs ignore case, so the DOI is lower-cased first.
 * - The ISBN-13 is preferred, as for Google Books.
 * - No description: Crossref says abstracts may be under the copyright of their publishers or authors, so none is
 *   requested. Crossref has no covers, no page counts and no prices.
 */
fun crossrefWorkToCollectedBook(work: CrossrefWork): CollectedBook {
    val detailUrl = "$DOI_RESOLVER_URL/${work.doi.trim().lowercase()}"
    val isbns = work.isbn.map { it.replace("-", "").trim() }.filter { it.isNotEmpty() }
    return CollectedBook(
        BookInfo.ApiBookInfo(
            id = scrapedBookId(detailUrl),
            title = work.title.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() },
            category = work.subject.filter { it.isNotBlank() }.take(MAX_CATEGORIES).takeIf { it.isNotEmpty() }?.joinToString(","),
            detailUrl = detailUrl,
            isbn = isbns.firstOrNull { it.length == ISBN_13_LENGTH } ?: isbns.firstOrNull(),
            authors = work.author.mapNotNull(::displayName).takeIf { it.isNotEmpty() },
            publishedDate = work.published?.let(::isoDate),
        )
    )
}

/** `given family` for a person, `name` for an organisation, `null` when neither is there. */
internal fun displayName(contributor: CrossrefContributor): String? =
    listOfNotNull(contributor.given?.trim(), contributor.family?.trim())
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .ifEmpty { contributor.name?.trim().orEmpty() }
        .takeIf { it.isNotEmpty() }

/** `[[2017]]` gives `2017`, `[[2017, 5, 3]]` gives `2017-05-03`; missing parts end the date. */
internal fun isoDate(date: CrossrefDate): String? {
    val parts = date.dateParts.firstOrNull().orEmpty().takeWhile { it != null }.filterNotNull()
    return parts.firstOrNull()?.let { year ->
        (listOf(year.toString()) + parts.drop(1).map { it.toString().padStart(DATE_PART_WIDTH, '0') }).joinToString("-")
    }
}
