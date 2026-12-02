package org.opira.scrapapi.scraper.adapters.outbound.gutendex

import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.common.utils.scrapedBookId

private const val GUTENBERG_EBOOK_URL = "https://www.gutenberg.org/ebooks"
private const val COVER_FORMAT = "image/jpeg"
private const val CATEGORY_SHELF_PREFIX = "Category: "
private const val MAX_CATEGORIES = 5
private const val TEXT_MEDIA = "Text"

/**
 * Project Gutenberg presents the summaries of its books as automatically generated, so a collected summary is marked
 * like the project's other AI-written text.
 */
internal val GUTENBERG_SUMMARY_PROVENANCE =
    FieldProvenance(FieldOrigin.AI, "Project Gutenberg (automatically generated summary)")

/** The download formats kept, by MIME type, with the name shown to readers. */
private val DOWNLOAD_FORMATS = linkedMapOf(
    "application/epub+zip" to "EPUB",
    "application/x-mobipocket-ebook" to "Kindle",
    "text/html" to "HTML",
    "text/plain; charset=utf-8" to "Plain text",
)

/** A text (not an audiobook) in the public domain: the only books collected. */
fun GutendexBook.isPublicDomainText(): Boolean = copyright == false && mediaType == TEXT_MEDIA

/**
 * Maps a Gutendex book to a collected API book.
 *
 * - The id is the one a record of the same book page always had (`scrapedBookId` of its Gutenberg page), so collecting
 *   a book again updates its record instead of adding another.
 * - The ebook number goes in the ISBN field, the existing convention for Project Gutenberg records (they have no ISBN).
 * - Gutendex gives no publication date and no page count.
 */
fun gutendexBookToCollectedBook(book: GutendexBook): CollectedBook {
    val detailUrl = "$GUTENBERG_EBOOK_URL/${book.id}"
    val summary = book.summaries.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    return CollectedBook(
        BookInfo.ApiBookInfo(
            id = scrapedBookId(detailUrl),
            title = book.title?.trim()?.takeIf { it.isNotEmpty() },
            price = null,
            cover = book.formats[COVER_FORMAT],
            category = categoriesOf(book).takeIf { it.isNotEmpty() }?.joinToString(","),
            detailUrl = detailUrl,
            description = summary,
            isbn = book.id.toString(),
            authors = book.authors.map { displayName(it.name) }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() },
            publishedDate = null,
            pageCount = null,
            language = book.languages.firstOrNull(),
            downloadLinks = DOWNLOAD_FORMATS.mapNotNull { (mime, name) -> book.formats[mime]?.let { name to it } }
                .toMap()
                .takeIf { it.isNotEmpty() },
            provenance = if (summary != null) mapOf(MissingField.DESCRIPTION to GUTENBERG_SUMMARY_PROVENANCE) else emptyMap(),
        )
    )
}

/** The `Category: …` bookshelves of the book, or its first subjects when it has none. */
private fun categoriesOf(book: GutendexBook): List<String> {
    val shelves = book.bookshelves.filter { it.startsWith(CATEGORY_SHELF_PREFIX) }.map { it.removePrefix(CATEGORY_SHELF_PREFIX).trim() }
    return (shelves.ifEmpty { book.subjects }).filter { it.isNotBlank() }.take(MAX_CATEGORIES)
}

/** `Austen, Jane` becomes `Jane Austen`; a name without a comma is kept as it is. */
internal fun displayName(name: String): String {
    val parts = name.split(", ", limit = 2).map { it.trim() }
    return if (parts.size == 2 && parts[1].isNotEmpty()) "${parts[1]} ${parts[0]}" else name.trim()
}
