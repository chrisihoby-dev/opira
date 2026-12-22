package org.opira.bookapi.application.adapters.inbound.book.service.mappers

import kotlinx.datetime.TimeZoneContext
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.ErroneousBookSummaryItem
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.model.InfrastructureErrorItem
import org.opira.book.domain.model.book.model.InfrastructureErrorSummaryItem
import org.opira.book.domain.model.book.model.PageParsingErrorItem
import org.opira.book.domain.model.book.model.PageParsingErrorSummaryItem
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.book.domain.model.book.model.ValidationFailedItem
import org.opira.book.domain.model.book.model.ValidationFailedSummaryItem
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull
import org.opira.bookapi.application.adapters.inbound.service.formatter.toDateTimeString
import org.opira.common.adapters.outbound.book.dtos.BookDto
import org.opira.common.adapters.outbound.book.dtos.BookFacetsDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.BookSummaryDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookErrorDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.FacetBucketDto
import org.opira.common.adapters.outbound.book.dtos.InfrastructureErrorDto
import org.opira.common.adapters.outbound.book.dtos.InfrastructureErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.PageParsingErrorDto
import org.opira.common.adapters.outbound.book.dtos.PageParsingErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.SearchResponse
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedDto
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedSummaryDto

/**
 * Maps domain-level search results into transport-layer book search responses.
 *
 * - [BookResult] → [BookSearchResponse] with a list of [BookSummaryDto]
 * - [ErroneousBookResult] → [ErroneousBookSearchResponse] with [ErroneousBookDto]
 * - [EncounteredExternalError] → [BookSearchErrorDto]
 *
 * Date-time fields are formatted using the current system time zone via [toDateTimeString].
 */
fun bookResultToBookSearchResponse(bookResult: SearchResultModel): SearchResponse =
    when (bookResult) {
        is BookResult -> BookSearchResponse(
            items = bookResult.books.map { bookItem ->
                BookSummaryDto(
                    id = bookItem.id,
                    source = bookItem.source,
                    title = bookItem.title,
                    cover = bookItem.cover,
                    categories = bookItem.categories,
                    isbn = bookItem.isbn,
                    authors = bookItem.authors,
                    publishedDate = bookItem.publishedDate,
                    pageCount = bookItem.pageCount,
                    downloadLinks = bookItem.downloadLinks,
                    language = bookItem.language.toLanguageCodeOrNull(),
                    originalCover = bookItem.originalCover,
                )
            },
            currentPage = bookResult.currentPage,
            pageSize = bookResult.pageSize,
            totalCount = bookResult.totalCount,
            totalPages = bookResult.totalPages,
            hasNext = bookResult.hasNext,
            hasPrevious = bookResult.hasPrevious,
            nextCursor = bookResult.nextCursor,
        )

        is ErroneousBookResult -> ErroneousBookSearchResponse(
            items = bookResult.erroneousBooks.map { bookItem ->
                when (bookItem) {
                    is ValidationFailedSummaryItem -> ValidationFailedSummaryDto(
                        id = bookItem.id,
                        source = bookItem.source,
                        title = bookItem.title,
                        cover = bookItem.cover,
                        categories = bookItem.categories,
                        isbn = bookItem.isbn,
                        authors = bookItem.authors,
                        publishedDate = bookItem.publishedDate,
                        pageCount = bookItem.pageCount,
                        detailUrl = bookItem.detailUrl,
                        errors = bookItem.errors.map { err ->
                            ErroneousBookErrorDto(type = err.type, message = err.message)
                        },
                        missingFields = bookItem.missingFieldKeys(),
                    )
                    is PageParsingErrorSummaryItem -> PageParsingErrorSummaryDto(
                        id = bookItem.id,
                        source = bookItem.source,
                        title = bookItem.title,
                        cover = bookItem.cover,
                        categories = bookItem.categories,
                        isbn = bookItem.isbn,
                        authors = bookItem.authors,
                        publishedDate = bookItem.publishedDate,
                        pageCount = bookItem.pageCount,
                        detailUrl = bookItem.detailUrl,
                        errors = bookItem.errors.map { err ->
                            ErroneousBookErrorDto(type = err.type, message = err.message)
                        },
                        missingFields = bookItem.missingFieldKeys(),
                    )
                    is InfrastructureErrorSummaryItem -> InfrastructureErrorSummaryDto(
                        id = bookItem.id,
                        source = bookItem.source,
                        detailUrl = bookItem.detailUrl,
                        errors = bookItem.errors.map { err ->
                            ErroneousBookErrorDto(type = err.type, message = err.message)
                        },
                        missingFields = bookItem.missingFieldKeys(),
                    )
                }
            },
            currentPage = bookResult.currentPage,
            pageSize = bookResult.pageSize,
            totalCount = bookResult.totalCount,
            totalPages = bookResult.totalPages,
            hasNext = bookResult.hasNext,
            hasPrevious = bookResult.hasPrevious,
        )

        is EncounteredExternalError -> BookSearchErrorDto(bookResult.message, bookResult.cause ?: "Unknown error")
    }

/** The facets as the API answers them. */
fun toBookFacetsDto(facets: BookFacets): BookFacetsDto = BookFacetsDto(
    languages = facets.languages.map(::toFacetBucketDto),
    decades = facets.decades.map(::toFacetBucketDto),
    categories = facets.categories.map(::toFacetBucketDto),
    authors = facets.authors.map(::toFacetBucketDto),
)

private fun toFacetBucketDto(bucket: FacetBucket) = FacetBucketDto(bucket.value, bucket.count, bucket.label)

fun toBookDto(bookItem: BookItem): BookDto = BookDto(
    id = bookItem.id,
    source = bookItem.source,
    title = bookItem.title.orEmpty(),
    price = bookItem.price,
    cover = bookItem.cover.orEmpty(),
    categories = bookItem.categories,
    description = bookItem.description,
    isbn = bookItem.isbn,
    createdAt = bookItem.createdAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
    updatedAt = bookItem.updatedAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
    authors = bookItem.authors,
    publishedDate = bookItem.publishedDate,
    language = bookItem.language.toLanguageCodeOrNull(),
    pageCount = bookItem.pageCount,
    downloadLinks = bookItem.downloadLinks,
    detailUrl = bookItem.detailUrl,
    previewLink = bookItem.previewLink,
    descriptionAiWritten = bookItem.provenance[MissingField.DESCRIPTION]?.origin == FieldOrigin.AI,
    originalCover = bookItem.originalCover,
)

fun toErroneousBookDto(bookItem: ErroneousBookItem): ErroneousBookDto = when (bookItem) {
    is ValidationFailedItem -> ValidationFailedDto(
        id = bookItem.id,
        source = bookItem.source,
        title = bookItem.title,
        price = bookItem.price,
        cover = bookItem.cover,
        categories = bookItem.categories,
        description = bookItem.description,
        isbn = bookItem.isbn,
        createdAt = bookItem.createdAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
        updatedAt = bookItem.updatedAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
        authors = bookItem.authors,
        publishedDate = bookItem.publishedDate,
        pageCount = bookItem.pageCount,
        language = bookItem.language,
        previewLink = bookItem.previewLink,
        detailUrl = bookItem.detailUrl,
        errors = bookItem.errors.map { err ->
            ErroneousBookErrorDto(type = err.type, message = err.message)
        }
    )
    is PageParsingErrorItem -> PageParsingErrorDto(
        id = bookItem.id,
        source = bookItem.source,
        title = bookItem.title,
        price = bookItem.price,
        cover = bookItem.cover,
        categories = bookItem.categories,
        description = bookItem.description,
        isbn = bookItem.isbn,
        createdAt = bookItem.createdAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
        updatedAt = bookItem.updatedAt?.toDateTimeString(TimeZoneContext.System.currentTimeZone()),
        authors = bookItem.authors,
        publishedDate = bookItem.publishedDate,
        pageCount = bookItem.pageCount,
        language = bookItem.language,
        previewLink = bookItem.previewLink,
        detailUrl = bookItem.detailUrl,
        errors = bookItem.errors.map { err ->
            ErroneousBookErrorDto(type = err.type, message = err.message)
        }
    )
    is InfrastructureErrorItem -> InfrastructureErrorDto(
        id = bookItem.id,
        source = bookItem.source,
        detailUrl = bookItem.detailUrl,
        errors = bookItem.errors.map { err ->
            ErroneousBookErrorDto(type = err.type, message = err.message)
        }
    )
}

/** The API names of the mandatory fields this record lacks, in the order of the form. */
private fun ErroneousBookSummaryItem.missingFieldKeys(): List<String> = missingFields.sortedBy { it.ordinal }.map { it.key }
