package org.opira.book.domain.model.book.model

import kotlin.time.Instant


/**
 * Marker for domain-level values used during book processing/validation.
 *
 * Implementations typically represent either domain errors or domain entities/value objects
 * exchanged across use cases.
 */
sealed interface BaseBookDomainError

/**
 * Marker for models that represent the result of a search or listing operation
 * (e.g., paged results of books or erroneous books).
 */
sealed interface SearchResultModel

/**
 * A generic domain error with a human-readable [message].
 */
data class DefaultDomainBaseBookError(val message: String) : BaseBookDomainError

/**
 * A domain error tied to a specific book [id], with a human-readable [message].
 */
data class DomainBaseBookErrorWithId(val id: String, val message: String) : BaseBookDomainError

/**
 * An error that occurred while interacting with external systems (network/API/storage/etc.).
 *
 * @property message short description of the error
 * @property cause optional underlying cause message for diagnostics
 */
sealed interface EncounteredExternalError : BaseBookDomainError, SearchResultModel {
    val message: String
    val cause: String?
    val url: String?
}

data class GenericExternalError(
    override val message: String,
    override val cause: String? = "",
    override val url: String? = null
) : EncounteredExternalError

data class AccessRefusedError(
    override val message: String,
    override val cause: String? = "",
    override val url: String? = null
) : EncounteredExternalError

data class PageParsingError(
    override val message: String,
    val pageUrl: String,
    override val cause: String? = "",
    override val url: String? = pageUrl
) : EncounteredExternalError

data class SourceUnavailableError(
    override val message: String,
    override val cause: String? = "",
    override val url: String? = null
) : EncounteredExternalError


/**
 * Paged search result of valid books.
 *
 * @property books items returned for the current page
 * @property currentPage zero-based page index
 * @property pageSize requested page size
 * @property totalCount total number of items matching the query
 * @property totalPages total number of pages (= ceil(totalCount / pageSize))
 * @property hasNext whether there is another page after [currentPage]
 * @property hasPrevious whether there is a page before [currentPage]
 * @property nextCursor when browsing without a search term and there is a next page: the id to pass as
 * [BookSearchQuery.afterId] to continue after the last book of this page. `null` otherwise.
 * @property facets the counts that narrow the search, when they were asked for and the server could compute them
 */
data class BookResult(
    val books: List<BookSummaryItem>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
    val nextCursor: String? = null,
    val facets: BookFacets? = null,
) : SearchResultModel

/**
 * Paged search result of books that contain validation or data errors.
 *
 * @property erroneousBooks items returned for the current page
 * @property currentPage zero-based page index
 * @property pageSize requested page size
 * @property totalCount total number of erroneous items
 * @property totalPages total number of pages (= ceil(totalCount / pageSize))
 * @property hasNext whether there is another page after [currentPage]
 * @property hasPrevious whether there is a page before [currentPage]
 */
data class ErroneousBookResult(
    val erroneousBooks: List<ErroneousBookSummaryItem>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
) : SearchResultModel

/**
 * A lightweight summary of a book used in search/listing results.
 */
data class BookSummaryItem(
    val id: String,
    val source: String,
    val title: String?,
    val cover: String?,
    val categories: List<String>,
    val isbn: String?,
    val authors: List<String>,
    val publishedDate: String?,
    val pageCount: Int?,
    val downloadLinks: Map<String, String>? = null,
    /** As stored (`en`, `eng`, `English`...); use [toLanguageCodeOrNull] to show it. */
    val language: String? = null,
    /**
     * The source's own link to the cover when [cover] is a copy on the stack's storage: what the clients load when the
     * copy cannot be loaded. Absent otherwise.
     */
    val originalCover: String? = null,
)

/**
 * A single book item displayed in a search/listing result.
 * All fields except [id] may be null or optional depending on the source of data.
 *
 * @property id unique identifier of the book
 * @property title optional title
 * @property price optional price
 * @property cover optional cover image URL/reference
 * @property categories list of categories associated with the book
 * @property description optional description/summary
 * @property isbn optional ISBN
 * @property createdAt optional creation timestamp
 * @property updatedAt optional last update timestamp
 * @property authors list of authors (may be empty)
 * @property publishedDate optional published date (raw string)
 * @property pageCount optional number of pages
 * @property language optional language code (e.g., "en")
 */
data class BookItem(
    val id: String,
    val source: String,
    val title: String?,
    val price: Float?,
    val cover: String?,
    val categories: List<String>,
    val description: String?,
    val isbn: String?,
    val createdAt: Instant?,
    val updatedAt: Instant?,
    val authors: List<String>,
    val publishedDate: String?,
    val pageCount: Int?,
    val language: String?,
    val downloadLinks: Map<String, String>? = null,
    val detailUrl: String? = null,
    val previewLink: String? = null,
    val provenance: Map<MissingField, FieldProvenance> = emptyMap(),
    /**
     * The source's own link to the cover when [cover] is a copy on the stack's storage: what the clients load when the
     * copy cannot be loaded. Absent otherwise.
     */
    val originalCover: String? = null,
)

/**
 * Represents a detailed error or validation failure for a book.
 * @property type The string representation of the error type (e.g. "VALIDATION", "ACCESS_REFUSED")
 * @property message The human-readable message associated with this error
 */
data class BookErrorDetail(
    val type: String,
    val message: String
)

/**
 * Represents a book (or a URL) that has been encountered during the scraping process but failed to be processed properly.
 */
sealed interface ErroneousBookItem {
    val id: String
    val source: String
    val detailUrl: String?
    val errors: List<BookErrorDetail>

    /** Download links by format name, as collected. Only a stored scraped record has them; the others answer `null`. */
    val downloadLinks: Map<String, String>? get() = null
}

data class ValidationFailedItem(
    override val id: String,
    override val source: String,
    val title: String?,
    val price: Float?,
    val cover: String?,
    val categories: List<String> = emptyList(),
    val description: String?,
    val isbn: String?,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    override val detailUrl: String? = null,
    override val errors: List<BookErrorDetail> = emptyList(),
    override val downloadLinks: Map<String, String>? = null,
) : ErroneousBookItem

data class PageParsingErrorItem(
    override val id: String,
    override val source: String,
    val title: String? = null,
    val price: Float? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val authors: List<String> = emptyList(),
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    override val detailUrl: String,
    override val errors: List<BookErrorDetail>,
    override val downloadLinks: Map<String, String>? = null,
) : ErroneousBookItem

data class InfrastructureErrorItem(
    override val id: String,
    override val source: String,
    override val detailUrl: String,
    override val errors: List<BookErrorDetail>,
) : ErroneousBookItem

sealed interface ErroneousBookSummaryItem {
    val id: String
    val source: String
    val detailUrl: String?
    val errors: List<BookErrorDetail>

    /** The mandatory fields this record lacks, read from its stored errors. */
    val missingFields: Set<MissingField> get() = missingFieldsOf(errors.map { it.message })
}

data class ValidationFailedSummaryItem(
    override val id: String,
    override val source: String,
    val title: String?,
    val cover: String?,
    val categories: List<String> = emptyList(),
    val isbn: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    override val detailUrl: String? = null,
    override val errors: List<BookErrorDetail> = emptyList(),
) : ErroneousBookSummaryItem

data class PageParsingErrorSummaryItem(
    override val id: String,
    override val source: String,
    val title: String? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    override val detailUrl: String,
    override val errors: List<BookErrorDetail>,
) : ErroneousBookSummaryItem

data class InfrastructureErrorSummaryItem(
    override val id: String,
    override val source: String,
    override val detailUrl: String,
    override val errors: List<BookErrorDetail>,
) : ErroneousBookSummaryItem
