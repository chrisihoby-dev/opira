package org.opira.common.adapters.outbound.book


import arrow.core.raise.catch
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import org.opira.book.domain.model.book.model.BookErrorDetail
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.ErroneousBookSummaryItem
import org.opira.book.domain.model.book.model.InfrastructureErrorSummaryItem
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.PageParsingErrorSummaryItem
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.book.domain.model.book.model.ValidationFailedSummaryItem
import org.opira.common.adapters.outbound.book.dtos.BookDto
import org.opira.common.adapters.outbound.book.dtos.BookFacetsDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.BookSummaryDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSummaryDto
import org.opira.common.adapters.outbound.book.dtos.FacetBucketDto
import org.opira.common.adapters.outbound.book.dtos.InfrastructureErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.PageParsingErrorSummaryDto
import org.opira.common.adapters.outbound.book.dtos.SearchResponse
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedSummaryDto
import org.opira.common.routes.BookDetail
import org.opira.common.routes.BookSearchRouting.Books
import kotlin.time.Instant

private const val FIRST_PAGE = 0

/**
 * Adapter that calls the Book API to perform search and error listing operations.
 *
 * This repository uses Ktor's typed [io.ktor.resources.Resource] routes defined in
 * [org.opira.common.routes.BookSearchRouting] to invoke the backend and then maps the
 * transport DTOs to domain models from [org.opira.book.domain.model.book.model].
 *
 * Notes:
 * - The returned type is a domain-level [org.opira.book.domain.model.book.model.SearchResultModel].
 * - Any API error is represented by a transport [org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto]
 *   and is converted to an [kotlinx.io.IOException].
 */
class BookSearchRepository(private val httpClient: HttpClient) {

    /**
     * Searches books paginated by delegating to the backend search endpoint.
     *
     * @param query the search parameters encapsulated in a BookSearchQuery
     * @return a domain [org.opira.book.domain.model.book.model.SearchResultModel]
     * @throws IOException when the backend returns a [org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto]
     */
    suspend fun search(
        query: BookSearchQuery
    ): SearchResultModel {
        val searchResult = catch({
            val sourceParam = when (query.sourceFilter) {
                is BookSourceFilter.All -> null
                is BookSourceFilter.ScrapedOnly -> "SCRAP"
                is BookSourceFilter.ApiOnly -> "API"
            }
            httpClient.get(
                Books(
                    searchTerm = query.searchTerm,
                    page = query.page,
                    pageSize = query.pageSize,
                    source = sourceParam,
                    language = query.filters.languages.toList(),
                    category = query.filters.categories.toList(),
                    author = query.filters.authors.toList(),
                    yearFrom = query.filters.yearFrom,
                    yearTo = query.filters.yearTo,
                    // The counts depend on the search, not on the page: the scroll that asks for page after page
                    // takes them once, with the first page.
                    facets = query.page == FIRST_PAGE,
                )
            ).body<SearchResponse>()
        }) {
            BookSearchErrorDto(error = "Backend issue occurred. Try again later.", cause = it.message.orEmpty())
        }

        return bookSearchResponseToBookModel(searchResult)
    }

    /**
     * Fetches a detailed book by its ID.
     */
    suspend fun getBookById(id: String): BookItem? {
        return runCatching {
            val bookDto = httpClient.get(BookDetail(id)).body<BookDto>()
            bookDtoToBookItem(bookDto)
        }.recoverCatching {
            if (it is ClientRequestException && it.response.status == HttpStatusCode.NotFound) {
                null
            } else {
                throw it
            }
        }.getOrThrow()
    }

    /**
     * Maps a transport [BookDto] to a domain-level [BookItem].
     */
    private fun bookDtoToBookItem(bookDto: BookDto): BookItem = BookItem(
        id = bookDto.id,
        source = bookDto.source,
        title = bookDto.title, price = bookDto.price,
        cover = bookDto.cover,
        categories = bookDto.categories,
        description = bookDto.description,
        isbn = bookDto.isbn,
        createdAt = bookDto.createdAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
        updatedAt = bookDto.updatedAt?.let { runCatching { Instant.parse(it) }.getOrNull() },
        authors = bookDto.authors,
        publishedDate = bookDto.publishedDate,
        pageCount = bookDto.pageCount,
        language = bookDto.language,
        downloadLinks = bookDto.downloadLinks,
        detailUrl = bookDto.detailUrl,
        previewLink = bookDto.previewLink,
        // The public record only says whether the description was written by a model, never which one.
        provenance = if (bookDto.descriptionAiWritten) {
            mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI))
        } else {
            emptyMap()
        },
        originalCover = bookDto.originalCover,
    )

    /**
     * Maps a transport [BookSummaryDto] to a domain-level [BookSummaryItem].
     */
    private fun bookSummaryDtoToBookSummaryItem(bookDto: BookSummaryDto): BookSummaryItem = BookSummaryItem(
        id = bookDto.id,
        source = bookDto.source,
        title = bookDto.title, cover = bookDto.cover,
        categories = bookDto.categories, isbn = bookDto.isbn, authors = bookDto.authors,
        publishedDate = bookDto.publishedDate, pageCount = bookDto.pageCount,
        downloadLinks = bookDto.downloadLinks,
        language = bookDto.language,
        originalCover = bookDto.originalCover,
    )


    /**
     * Maps a transport [ErroneousBookSummaryDto] to a domain-level [ErroneousBookSummaryItem].
     */
    private fun erroneousBookSummaryDtoToErroneousBookSummaryItem(
        bookDto: ErroneousBookSummaryDto
    ): ErroneousBookSummaryItem = when (bookDto) {
        is ValidationFailedSummaryDto -> ValidationFailedSummaryItem(
            id = bookDto.id, source = bookDto.source, title = bookDto.title,
            cover = bookDto.cover,
            categories = bookDto.categories,
            isbn = bookDto.isbn,
            authors = bookDto.authors,
            publishedDate = bookDto.publishedDate,
            pageCount = bookDto.pageCount,
            errors = bookDto.errors.map { BookErrorDetail(type = it.type, message = it.message) },
            detailUrl = bookDto.detailUrl
        )
        is PageParsingErrorSummaryDto -> PageParsingErrorSummaryItem(
            id = bookDto.id, source = bookDto.source, title = bookDto.title,
            cover = bookDto.cover,
            categories = bookDto.categories,
            isbn = bookDto.isbn,
            authors = bookDto.authors,
            publishedDate = bookDto.publishedDate,
            pageCount = bookDto.pageCount,
            errors = bookDto.errors.map { BookErrorDetail(type = it.type, message = it.message) },
            detailUrl = bookDto.detailUrl
        )
        is InfrastructureErrorSummaryDto -> InfrastructureErrorSummaryItem(
            id = bookDto.id, source = bookDto.source,
            errors = bookDto.errors.map { BookErrorDetail(type = it.type, message = it.message) },
            detailUrl = bookDto.detailUrl
        )
    }

    /** Maps the transport facets to the domain ones. */
    private fun bookFacetsDtoToBookFacets(facets: BookFacetsDto): BookFacets = BookFacets(
        languages = facets.languages.map(::facetBucketDtoToFacetBucket),
        decades = facets.decades.map(::facetBucketDtoToFacetBucket),
        categories = facets.categories.map(::facetBucketDtoToFacetBucket),
        authors = facets.authors.map(::facetBucketDtoToFacetBucket),
    )

    private fun facetBucketDtoToFacetBucket(bucket: FacetBucketDto): FacetBucket =
        FacetBucket(value = bucket.value, count = bucket.count, label = bucket.label)

    /**
     * Translates a polymorphic transport [SearchResponse] into a domain [SearchResultModel].
     * Throws an [IOException] when the response represents an API error.
     */
    private fun bookSearchResponseToBookModel(searchResult: SearchResponse): SearchResultModel = when (searchResult) {
        is BookSearchResponse -> BookResult(
            books = searchResult.items.map(::bookSummaryDtoToBookSummaryItem),
            currentPage = searchResult.currentPage,
            pageSize = searchResult.pageSize,
            totalCount = searchResult.totalCount,
            totalPages = searchResult.totalPages,
            hasNext = searchResult.hasNext,
            hasPrevious = searchResult.hasPrevious,
            nextCursor = searchResult.nextCursor,
            facets = searchResult.facets?.let(::bookFacetsDtoToBookFacets),
        )

        is ErroneousBookSearchResponse -> ErroneousBookResult(
            erroneousBooks = searchResult.items.map(::erroneousBookSummaryDtoToErroneousBookSummaryItem),
            currentPage = searchResult.currentPage,
            pageSize = searchResult.pageSize,
            totalCount = searchResult.totalCount,
            totalPages = searchResult.totalPages,
            hasNext = searchResult.hasNext,
            hasPrevious = searchResult.hasPrevious
        )

        is BookSearchErrorDto -> throw BookSearchException(searchResult.error, searchResult.cause)
    }
}

class BookSearchException(val error: String, val detail: String?) : RuntimeException()
