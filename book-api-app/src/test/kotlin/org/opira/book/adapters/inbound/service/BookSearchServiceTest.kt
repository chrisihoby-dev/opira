package org.opira.book.adapters.inbound.service

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.clearAllMocks
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBooksPaginatedSearcher
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.ValidationFailedSummaryItem
import org.opira.common.adapters.outbound.book.dtos.ValidationFailedSummaryDto
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.common.adapters.outbound.book.dtos.BookSearchErrorDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse


class BookSearchServiceTest : BehaviorSpec({

    beforeTest {
        clearAllMocks()
    }

    // Helper function to create a BookResult object
    fun createBookResult(count: Int, page: Int = 1, pageSize: Int = 10): BookResult {
        val books = List(count) { index ->
            BookSummaryItem(
                id = "$index",
                source = "API",
                title = "Book Title $index",
                cover = "https://example.com/cover-$index.jpg",
                categories = listOf("Category $index"),
                isbn = "ISBN-$index",
                authors = listOf("Author $index"),
                publishedDate = null,
                pageCount = null
            )
        }

        val totalCount = 100L
        val totalPages = (totalCount / pageSize).toInt() + if (totalCount % pageSize > 0) 1 else 0

        return BookResult(
            books = books,
            currentPage = page,
            pageSize = pageSize,
            totalCount = totalCount,
            totalPages = totalPages,
            hasNext = page < totalPages,
            hasPrevious = page > 1
        )
    }

    val page = 1
    val pageSize = 10
    var booksPaginatedSearcher: BooksPaginatedSearcher
    var findErroneousBooksFn: ErroneousBooksPaginatedSearcher
    var bookSearchService: BookSearchService
    Given("a BookSearchService with mocked dependencies") {

        val bookResult = createBookResult(3, page, pageSize)
        booksPaginatedSearcher = BooksPaginatedSearcher { _ -> bookResult }
        findErroneousBooksFn = ErroneousBooksPaginatedSearcher { _ ->
            ErroneousBookResult(
                erroneousBooks = emptyList(),
                currentPage = page,
                pageSize = pageSize,
                totalCount = 0,
                totalPages = 0,
                hasNext = false,
                hasPrevious = false,
            )
        }
        val bookDetailsFetcher = BookDetailsFetcher { null }
        val erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher { null }
        bookSearchService = BookSearchService(booksPaginatedSearcher, findErroneousBooksFn, bookDetailsFetcher, erroneousBookDetailsFetcher)

        When("findBooksBySearchTerm is called and returns a successful result") {
            val searchTerm = "kotlin"

            Then("it should return a BookSearchResponse with the correct data") {
                val result = bookSearchService.findBooksBySearchTerm(BookSearchQuery(searchTerm, page, pageSize, BookSourceFilter.All))

                // Verify the result
                result.shouldBeInstanceOf<BookSearchResponse>()

                // Verify the properties
                result.items.size shouldBe 3
                result.currentPage shouldBe page
                result.pageSize shouldBe pageSize
                result.totalCount shouldBe bookResult.totalCount
                result.totalPages shouldBe bookResult.totalPages
                result.hasNext shouldBe bookResult.hasNext
                result.hasPrevious shouldBe bookResult.hasPrevious

                val firstItem = result.items.first()
                firstItem.id shouldBe "0"
                firstItem.title shouldBe "Book Title 0"
                firstItem.cover shouldBe "https://example.com/cover-0.jpg"
                firstItem.categories shouldBe listOf("Category 0")
                firstItem.isbn shouldBe "ISBN-0"
                firstItem.authors shouldBe listOf("Author 0")


            }
        }

        When("findBooksBySearchTerm is called and returns an EncounteredExternalError") {
            val searchTerm = "kotlin"
            booksPaginatedSearcher = BooksPaginatedSearcher { _ -> GenericExternalError("Infra error", "Connection timeout") }
            findErroneousBooksFn = ErroneousBooksPaginatedSearcher { _ ->
                ErroneousBookResult(
                    erroneousBooks = emptyList(),
                    currentPage = page,
                    pageSize = pageSize,
                    totalCount = 0,
                    totalPages = 0,
                    hasNext = false,
                    hasPrevious = false,
                )
            }
            bookSearchService = BookSearchService(booksPaginatedSearcher, findErroneousBooksFn, bookDetailsFetcher, erroneousBookDetailsFetcher)

            Then("it should return a BookSearchErrorDto with the correct error message") {

                val result = bookSearchService.findBooksBySearchTerm(BookSearchQuery(searchTerm, page, pageSize, BookSourceFilter.All))

                // Verify the result
                result.shouldBeInstanceOf<BookSearchErrorDto>()

                // Verify the properties
                result.error shouldBe "Infra error"
                result.cause shouldBe "Connection timeout"

            }
        }

        When("findIncorrectBooks is called and returns a successful result with some erroneous books") {
            val erroneousBooks = listOf(
                ValidationFailedSummaryItem(
                    id = "1",
                    source = "API",
                    title = "Err Book 0",
                    cover = "https://example.com/err-cover-0.jpg",
                    categories = listOf("ErrCategory 0"),
                    isbn = "ERR-ISBN-0",
                    authors = listOf("Err Author 0")
                )
            )
            val totalCount = 100L
            val totalPages = (totalCount / pageSize).toInt() + if (totalCount % pageSize > 0) 1 else 0

            findErroneousBooksFn = ErroneousBooksPaginatedSearcher { _ ->
                ErroneousBookResult(
                    erroneousBooks = erroneousBooks,
                    currentPage = page,
                    pageSize = pageSize,
                    totalCount = totalCount,
                    totalPages = totalPages,
                    hasNext = page < totalPages,
                    hasPrevious = page > 1,
                )
            }
            bookSearchService = BookSearchService(booksPaginatedSearcher, findErroneousBooksFn, bookDetailsFetcher, erroneousBookDetailsFetcher)

            Then("it should return a BookSearchResponse with items mapped correctly and correct pagination") {
                val result = bookSearchService.findIncorrectBooks(BookSearchQuery("", page, pageSize, BookSourceFilter.All))

                result.shouldBeInstanceOf<ErroneousBookSearchResponse>()
                result.currentPage shouldBe page
                result.pageSize shouldBe pageSize
                result.totalCount shouldBe totalCount
                result.totalPages shouldBe totalPages
                result.hasNext shouldBe (page < totalPages)
                result.items.size shouldBe 1

                val firstItem = result.items.first() as ValidationFailedSummaryDto
                firstItem.id shouldBe "1"
                firstItem.title shouldBe "Err Book 0"
                firstItem.cover shouldBe "https://example.com/err-cover-0.jpg"
                firstItem.categories shouldBe listOf("ErrCategory 0")
                firstItem.isbn shouldBe "ERR-ISBN-0"
                firstItem.authors shouldBe listOf("Err Author 0")
                firstItem.authors shouldBe listOf("Err Author 0")
            }
        }

        When("findIncorrectBooks is called and returns a successful result with no erroneous books") {
            findErroneousBooksFn = ErroneousBooksPaginatedSearcher { _ ->
                ErroneousBookResult(
                    erroneousBooks = emptyList(),
                    currentPage = page,
                    pageSize = pageSize,
                    totalCount = 0,
                    totalPages = 0,
                    hasNext = false,
                    hasPrevious = false,
                )
            }
            bookSearchService = BookSearchService(booksPaginatedSearcher, findErroneousBooksFn, bookDetailsFetcher, erroneousBookDetailsFetcher)
            Then("it should return a BookSearchResponse with empty items and correct pagination") {
                val result = bookSearchService.findIncorrectBooks(BookSearchQuery("", page, pageSize, BookSourceFilter.All))

                result.shouldBeInstanceOf<ErroneousBookSearchResponse>()

                result.items.size shouldBe 0
                result.currentPage shouldBe page
                result.pageSize shouldBe pageSize
                result.totalCount shouldBe 0
                result.totalPages shouldBe 0
                result.hasNext shouldBe false
                result.hasPrevious shouldBe false
            }
        }

        When("findIncorrectBooks is called and returns an EncounteredExternalError") {
            findErroneousBooksFn = ErroneousBooksPaginatedSearcher { _ -> GenericExternalError("Infra error", "Connection timeout") }
            bookSearchService = BookSearchService(booksPaginatedSearcher, findErroneousBooksFn, bookDetailsFetcher, erroneousBookDetailsFetcher)

            Then("it should return a BookSearchErrorDto with the correct error message") {
                val result = bookSearchService.findIncorrectBooks(BookSearchQuery("", page, pageSize, BookSourceFilter.All))

                result.shouldBeInstanceOf<BookSearchErrorDto>()
                result.error shouldBe "Infra error"
                result.cause shouldBe "Connection timeout"
            }
        }

    }
})

