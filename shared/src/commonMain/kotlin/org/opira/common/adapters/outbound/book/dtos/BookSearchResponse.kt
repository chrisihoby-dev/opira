package org.opira.common.adapters.outbound.book.dtos


import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Marker interface for polymorphic book search responses coming from the API.
 *
 * Implementations include successful results for valid books [BookSearchResponse],
 * results for erroneous books [ErroneousBookSearchResponse], and errors [BookSearchErrorDto].
 */
@Serializable
sealed interface SearchResponse

/**
 * Transport DTO representing a lightweight book summary returned in search lists.
 *
 * @property language ISO 639-1 code (e.g., "en"), or `null` when the stored language is missing or cannot be told
 */
@Serializable
data class BookSummaryDto(
    val id: String,
    val source: String,
    val title: String?,
    val cover: String?,
    val categories: List<String> = emptyList(),
    val isbn: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val downloadLinks: Map<String, String>? = null,
    val language: String? = null,
    /** The source's own cover link when [cover] is a copy on the stack's storage; load it when the copy fails. */
    val originalCover: String? = null,
)

/**
 * Transport DTO representing a single valid book item returned by the API.
 *
 * @property id unique identifier of the book
 * @property title book title
 * @property price optional price
 * @property cover cover image URL/reference
 * @property categories list of category names
 * @property description optional description/summary
 * @property isbn optional ISBN
 * @property createdAt optional creation timestamp (ISO-8601 string)
 * @property updatedAt optional last update timestamp (ISO-8601 string)
 * @property authors list of authors
 * @property publishedDate optional published date
 * @property pageCount optional number of pages
 * @property language optional language code (e.g., "en")
 * @property previewLink optional preview link
 */
@Serializable
data class BookDto(
    val id: String,
    val source: String,
    val title: String,
    val price: Float? = null,
    val cover: String,
    val categories: List<String>,
    val description: String?,
    val isbn: String?,
    val createdAt: String?,
    val updatedAt: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val downloadLinks: Map<String, String>? = null,
    val detailUrl: String? = null,
    val previewLink: String? = null,
    /** True when the description was written by a language model and has not been verified. Absent means false. */
    val descriptionAiWritten: Boolean = false,
    /** The source's own cover link when [cover] is a copy on the stack's storage; load it when the copy fails. */
    val originalCover: String? = null,
)

/**
 * Transport DTO representing a single erroneous book item returned by the API.
 */
@Serializable
sealed interface ErroneousBookDto {
    val id: String
    val source: String
    val detailUrl: String?
    val errors: List<ErroneousBookErrorDto>
}

@Serializable
@SerialName("ValidationFailedDto")
data class ValidationFailedDto(
    override val id: String,
    override val source: String,
    val title: String?,
    val price: Float?,
    val cover: String?,
    val categories: List<String>,
    val description: String?,
    val isbn: String?,
    val createdAt: String?,
    val updatedAt: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    @EncodeDefault
    override val detailUrl: String? = null,
    override val errors: List<ErroneousBookErrorDto> = emptyList(),
) : ErroneousBookDto

@Serializable
@SerialName("PageParsingErrorDto")
data class PageParsingErrorDto(
    override val id: String,
    override val source: String,
    val title: String? = null,
    val price: Float? = null,
    val cover: String? = null,
    val categories: List<String> = emptyList(),
    val description: String? = null,
    val isbn: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val authors: List<String> = emptyList(),
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    override val detailUrl: String,
    override val errors: List<ErroneousBookErrorDto>,
) : ErroneousBookDto

@Serializable
@SerialName("InfrastructureErrorDto")
data class InfrastructureErrorDto(
    override val id: String,
    override val source: String,
    override val detailUrl: String,
    override val errors: List<ErroneousBookErrorDto>,
) : ErroneousBookDto

@Serializable
sealed interface ErroneousBookSummaryDto {
    val id: String
    val source: String
    val detailUrl: String?
    val errors: List<ErroneousBookErrorDto>

    /** The mandatory fields the record lacks (`title`, `cover`, `description`, `isbn`, `authors`), read from its errors. */
    val missingFields: List<String>
}

@Serializable
@SerialName("ValidationFailedSummaryDto")
data class ValidationFailedSummaryDto(
    override val id: String,
    override val source: String,
    val title: String?,
    val cover: String?,
    val categories: List<String> = emptyList(),
    val isbn: String?,
    val authors: List<String>,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    @EncodeDefault
    override val detailUrl: String? = null,
    override val errors: List<ErroneousBookErrorDto> = emptyList(),
    @EncodeDefault
    override val missingFields: List<String> = emptyList(),
) : ErroneousBookSummaryDto

@Serializable
@SerialName("PageParsingErrorSummaryDto")
data class PageParsingErrorSummaryDto(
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
    override val errors: List<ErroneousBookErrorDto>,
    @EncodeDefault
    override val missingFields: List<String> = emptyList(),
) : ErroneousBookSummaryDto

@Serializable
@SerialName("InfrastructureErrorSummaryDto")
data class InfrastructureErrorSummaryDto(
    override val id: String,
    override val source: String,
    override val detailUrl: String,
    override val errors: List<ErroneousBookErrorDto>,
    @EncodeDefault
    override val missingFields: List<String> = emptyList(),
) : ErroneousBookSummaryDto

/**
 * A transport DTO representing a specific validation or infrastructure error for a book.
 *
 * @property type The string representation of the error type (e.g. "VALIDATION", "ACCESS_REFUSED")
 * @property message The human-readable error description
 */
@Serializable
data class ErroneousBookErrorDto(
    val type: String,
    val message: String
)

/**
 * One value of a facet and how many books of the current search have it.
 *
 * @property value what to send back as a filter (`en`, `fiction`, `1990`, an author's name)
 * @property count books of the current search with this value
 * @property label what to show: a category written as a person reads it (`Fiction`), a decade (`1990s`). Equal to
 * [value] when there is nothing better; a language is a code the client names in the reader's language.
 */
@Serializable
data class FacetBucketDto(
    val value: String,
    val count: Long,
    @EncodeDefault
    val label: String = value,
)

/**
 * The counts that narrow a search. Each facet ignores its own filter and applies the others, so a reader who chose
 * `en` still sees the other languages with the counts they would give.
 *
 * @property languages ISO 639-1 codes, most common first
 * @property decades every decade that has books, oldest first; filter one with `yearFrom` its value and `yearTo`
 * its value plus nine
 * @property categories category keys (the heading, lower-cased), most common first
 * @property authors author names, most common first
 */
@Serializable
data class BookFacetsDto(
    val languages: List<FacetBucketDto>,
    val decades: List<FacetBucketDto>,
    val categories: List<FacetBucketDto>,
    val authors: List<FacetBucketDto>,
)

/**
 * Paginated response for valid book items.
 *
 * @property items list of [BookDto] contained in the current page
 * @property currentPage zero-based page index
 * @property pageSize requested page size
 * @property totalCount total number of matching items
 * @property totalPages total number of pages
 * @property hasNext whether there is a next page
 * @property hasPrevious whether there is a previous page
 * @property nextCursor when listing without a search term and there is a next page: pass it as `afterId` to continue
 * after the last book of this page. Absent otherwise.
 * @property facets the counts that narrow the search, present only when `facets=true` was asked and they could be
 * computed
 */
@Serializable
@SerialName("BookSearchResult")
data class BookSearchResponse(
    val items: List<BookSummaryDto>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
    val nextCursor: String? = null,
    val facets: BookFacetsDto? = null,
) : SearchResponse

/**
 * Paginated response for erroneous book items.
 *
 * @property items list of [ErroneousBookDto] contained in the current page
 * @property currentPage zero-based page index
 * @property pageSize requested page size
 * @property totalCount total number of matching items
 * @property totalPages total number of pages
 * @property hasNext whether there is a next page
 * @property hasPrevious whether there is a previous page
 */
@Serializable
@SerialName("ErroneousBookSearchResult")
data class ErroneousBookSearchResponse(
    val items: List<ErroneousBookSummaryDto>,
    val currentPage: Int,
    val pageSize: Int,
    val totalCount: Long,
    val totalPages: Int,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
) : SearchResponse

/**
 * Error payload returned when the search request fails on the server.
 *
 * @property error short error code or message
 * @property cause detailed message (if any)
 */
@Serializable
@SerialName("BookSearchError")
data class BookSearchErrorDto(val error: String, val cause: String) : SearchResponse
