package org.opira.book.domain.model.book.scraped

import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField

/**
 * Raw representation of a book as obtained from an external scraping or API source.
 *
 * All properties are optional except [id], as upstream sources may be incomplete.
 * The domain layer is responsible for validating and transforming this model into
 * a proper domain entity (see [org.opira.book.domain.model.book.entity.BookEntity]).
 *
 * @property title optional book title
 * @property price optional price as raw text (e.g., "£12.50"); parsing happens later
 * @property cover optional URL/reference to the cover image
 * @property originalCover the source's own cover link when [cover] holds a copy on the stack's storage, kept so a
 * client can fall back to it; null when [cover] is still the source's link.
 * @property category optional single category string (may contain comma-separated values)
 * @property detailUrl optional source detail page URL
 * @property description optional free-form description/summary
 * @property isbn optional ISBN identifier
 * @property authors optional list of author names
 * @property id unique identifier from the source system
 * @property publishedDate optional published date string
 * @property pageCount optional number of pages
 * @property language optional language code (e.g., "en")
 * @property downloadLinks optional map of format name to download URL (e.g. EPUB3, Kindle)
 * @property previewLink optional link to preview content (when supported)
 * @property provenance for the fields a catalog or a language model supplied, where the value came from. A field that
 * is not listed was written by a person or comes from the source itself.
 */
sealed interface BookInfo {
    val id: String
    val collectedBy: String?
    val title: String?
    val price: String?
    val cover: String?
    val originalCover: String?
    val category: String?
    val detailUrl: String?
    val description: String?
    val isbn: String?
    val authors: List<String>?
    val publishedDate: String?
    val pageCount: Int?
    val language: String?

    /**
     * Where catalog or model values came from. A fix carries it, and so does a collected record whose source supplied a
     * generated value (Project Gutenberg's summaries); other collected records answer an empty map.
     */
    val provenance: Map<MissingField, FieldProvenance> get() = emptyMap()

    /** Link to preview content. Only API records have one; the others answer `null`. */
    val previewLink: String? get() = null

    /** Download links by format name. Only scraped records have them; the others answer `null`. */
    val downloadLinks: Map<String, String>? get() = null

    data class ScrapedBookInfo(
        override val id: String,
        override val collectedBy: String? = null,
        override val title: String? = null,
        override val price: String? = null,
        override val cover: String? = null,
        override val category: String? = null,
        override val detailUrl: String? = null,
        override val description: String? = null,
        override val isbn: String? = null,
        override val authors: List<String>? = null,
        override val publishedDate: String? = null,
        override val pageCount: Int? = null,
        override val language: String? = null,
        override val downloadLinks: Map<String, String>? = null,
        override val provenance: Map<MissingField, FieldProvenance> = emptyMap(),
        override val originalCover: String? = null,
    ) : BookInfo

    data class ApiBookInfo(
        override val id: String,
        override val collectedBy: String? = null,
        override val title: String? = null,
        override val price: String? = null,
        override val cover: String? = null,
        override val category: String? = null,
        override val detailUrl: String? = null,
        override val description: String? = null,
        override val isbn: String? = null,
        override val authors: List<String>? = null,
        override val publishedDate: String? = null,
        override val pageCount: Int? = null,
        override val language: String? = null,
        override val previewLink: String? = null,
        override val downloadLinks: Map<String, String>? = null,
        override val provenance: Map<MissingField, FieldProvenance> = emptyMap(),
        override val originalCover: String? = null,
    ) : BookInfo
}
