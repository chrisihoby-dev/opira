@file:OptIn(ExperimentalRaiseAccumulateApi::class)

package org.opira.book.domain.model.book.entity

import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.RaiseAccumulate
import arrow.core.raise.catch
import arrow.core.raise.context.ensureOrAccumulate
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.ValidationMessages
import org.opira.book.domain.model.book.model.isStoredCoverPath
import org.opira.book.domain.model.book.scraped.BookInfo

/**
 * Domain entity representing a validated and normalized book.
 *
 * Instances are created from raw scraped/API data via the provided factory method, which
 * accumulates validation errors using Arrow's `Raise`/`accumulate` facilities.
 *
 *
 * @property isbn normalized ISBN
 * @property title non-empty title
 * @property coverImage non-empty cover image URL/reference
 * @property originalCover the source's own cover link when [coverImage] is a copy on the stack's storage; null when
 * the cover is the source's link, or when the save does not say (an admin's edit keeps the stored one then)
 * @property description non-empty description
 * @property categories list of normalized category names
 * @property price optional price as float (0.0f when absent or unparsable)
 * @property authors list of authors (may be empty unless authors are required)
 * @property id unique identifier from the source system
 * @property publishedDate optional published date string
 * @property pageCount optional number of pages
 * @property language optional language code (e.g., "en")
 * @property previewLink optional link to preview content
 * @property provenance where the value of a field came from, for the fields a catalog or a language model supplied.
 * A field that is not listed was written by a person or comes from the source itself.
 */
data class BookEntity(
    val isbn: String,
    val title: String,
    val coverImage: String,
    val description: String,
    val categories: List<String> = emptyList(),
    val price: Float? = null,
    val authors: List<String>,
    val id: String,
    val publishedDate: String? = null,
    val pageCount: Int? = null,
    val language: String? = null,
    val previewLink: String? = null,
    val detailUrl: String? = null,
    val downloadLinks: Map<String, String>? = null,
    val source: BookSource,
    val provenance: Map<MissingField, FieldProvenance> = emptyMap(),
    val originalCover: String? = null,
)

/**
 * Internal builder that performs field-level checks and accumulates errors.
 */
context(_: RaiseAccumulate<BaseBookDomainError>)
internal fun createBookEntityFromCollectedBook(
    bookInfo: BookInfo,
    requiresAuthors: Boolean = false,
): BookEntity {
    // A price that does not parse counts as no price, as a missing one does.
    val convertedPrice = catch({ bookInfo.price?.removePrefix("£")?.toFloat() }) { null }
    ensureOrAccumulate(
        isTextFilled(bookInfo.isbn),
        buildErrorWithId(bookInfo.id, ValidationMessages.ISBN_MISSING)
    )
    ensureOrAccumulate(
        isTextFilled(bookInfo.title),
        buildErrorWithId(bookInfo.id, ValidationMessages.TITLE_MISSING)
    )
    ensureOrAccumulate(
        isTextFilled(bookInfo.cover),
        buildErrorWithId(bookInfo.id, ValidationMessages.COVER_MISSING)
    )
    bookInfo.cover?.takeIf { it.isNotBlank() }?.let { coverUrl ->
        ensureOrAccumulate(
            coverUrl.isAcceptedCover(),
            buildErrorWithId(bookInfo.id, "Cover Image URL must use http or https scheme")
        )
    }
    ensureOrAccumulate(
        isTextFilled(bookInfo.description),
        buildErrorWithId(bookInfo.id, ValidationMessages.DESCRIPTION_MISSING)
    )
    bookInfo.category?.let { categoryString ->
        ensureOrAccumulate(
            isTextFilled(categoryString),
            buildErrorWithId(bookInfo.id, "Categories should not be blank if provided")
        )
    }
    bookInfo.previewLink?.takeIf { it.isNotBlank() }?.let { previewUrl ->
        ensureOrAccumulate(
            previewUrl.isValidHttpUrl(),
            buildErrorWithId(bookInfo.id, "Preview link must use http or https scheme")
        )
    }
    bookInfo.downloadLinks?.forEach { (name, link) ->
        ensureOrAccumulate(
            link.isValidHttpUrl(),
            buildErrorWithId(bookInfo.id, "Download link for $name must use http or https scheme")
        )
    }
    convertedPrice?.let {
        ensureOrAccumulate(it > 0) {
            DomainBaseBookErrorWithId(
                id = bookInfo.id,
                "Price should be positive (${bookInfo.price})"
            )
        }
    }
    if (requiresAuthors) {
        val authors = bookInfo.authors
        ensureOrAccumulate(
            authors?.isNotEmpty() == true && authors.any { it.isNotBlank() },
            buildErrorWithId(bookInfo.id, ValidationMessages.AUTHORS_MISSING)
        )
    }

    return createBookEntity(bookInfo, convertedPrice)
}

/**
 * Creates the final [BookEntity] by normalizing raw values from [BookInfo].
 * Assumes validation has already taken place.
 */
private fun createBookEntity(
    bookInfo: BookInfo,
    convertedPrice: Float?,
): BookEntity = BookEntity(
    isbn = bookInfo.isbn.orEmpty(),
    title = bookInfo.title.orEmpty(),
    coverImage = bookInfo.cover.orEmpty(),
    description = bookInfo.description.orEmpty(),
    categories = bookInfo.category?.split(",")
        ?.map { it.trim() }.orEmpty(),
    price = convertedPrice ?: 0.0f,
    id = bookInfo.id,
    authors = bookInfo.authors.orEmpty(),
    publishedDate = bookInfo.publishedDate,
    pageCount = bookInfo.pageCount,
    language = bookInfo.language,
    previewLink = bookInfo.previewLink,
    detailUrl = bookInfo.detailUrl,
    downloadLinks = bookInfo.downloadLinks,
    provenance = bookInfo.provenance,
    originalCover = bookInfo.originalCover,
    source = when (bookInfo) {
        is BookInfo.ScrapedBookInfo -> BookSource.Scrap
        is BookInfo.ApiBookInfo -> BookSource.Api
    }
)


/**
 * Utility for building a deferred error with [id] and [message].
 */
private fun buildErrorWithId(id: String?, message: String): () -> DomainBaseBookErrorWithId =
    { DomainBaseBookErrorWithId(id.orEmpty(), message) }

/**
 * Checks whether the given [value] is not null and not blank.
 */
fun isTextFilled(value: String?): Boolean =
    value?.let { it.isNotBlank() && it.isNotEmpty() } == true

/**
 * Validates that a string is a safe HTTP or HTTPS URL, rejecting dangerous schemes like javascript: or data:.
 */
fun String.isValidHttpUrl(): Boolean {
    val trimmed = trim()
    val isHttpOrHttps = trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    val hasNoDangerousScheme = !trimmed.contains("javascript:", ignoreCase = true) &&
        !trimmed.contains("data:", ignoreCase = true)
    return isHttpOrHttps && hasNoDangerousScheme
}

/**
 * True when a book may keep this as its cover: an http(s) link ([isValidHttpUrl]), or the path of a cover stored on
 * the stack's own storage ([isStoredCoverPath]). Anything else (a `data:` URL, another scheme, another path) is not.
 */
fun String.isAcceptedCover(): Boolean = isValidHttpUrl() || isStoredCoverPath()
