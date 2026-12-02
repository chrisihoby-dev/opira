package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.ints.shouldBeExactly
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.inbound.collection.invoke
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookSaver
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.collection.integrateCollectedBooks
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.model.ProcessReportModel

import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.response.BooksOperationResponse.Failure
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos


class CollectedBooksIntegrationUseCaseTest : BehaviorSpec({
    val booksValidatorResult = BooksValidationUseCase { bookInfos, authorsRequired ->
        validateBooks(bookInfos, authorsRequired)
    }

    fun createBooksValidationStorageUseCase(
        entitiesSaver: BookEntitiesSaver
    ): BooksValidationStorageUseCase = BooksValidationStorageUseCase { bookInfos, authorsRequired, bookErrorsSaver ->
        saveAndValidateBooks(
            validateBooks = booksValidatorResult,
            bookEntitiesSaver = entitiesSaver,
            purgeResolvedRecords = ResolvedRecordsPurger { },
            validBookIsbns = ValidBookIsbnLookup { emptySet() },
            bookInfos = bookInfos,
            authorsRequired = authorsRequired,
            bookErrorsSaver = bookErrorsSaver
        )
    }

    fun createCollectedBooksIntegrationUseCase(
        collectedBookSaver: CollectedBookSaver,
        booksValidatorSaver: BooksValidationStorageUseCase,
        bookErrorsSaver: BookErrorsSaver
    ): CollectedBooksIntegrationUseCase = CollectedBooksIntegrationUseCase { books, authorsRequired ->
        integrateCollectedBooks(
            collectedBookSaver = collectedBookSaver,
            booksValidatorSaver = booksValidatorSaver,
            bookErrorsSaver = bookErrorsSaver,
            books = books,
            authorsRequired = authorsRequired
        )
    }

    val validscrapedBooks = buildList {
        repeat(9) {
            add(
                CollectedBookInfos.CollectedBook(BookInfo.ScrapedBookInfo(
                    title = "Book Title ",
                    cover = "https://example.com/cover-$it.jpg",
                    description = "Description for book 0",
                    category = "Category 0",
                    price = "10.99",
                    authors = List(3) { index -> "Author #$index" },
                    detailUrl = "https://example.com/cover-detail-$it.jpg",
                    isbn = "ISBN-$it",
                    id = it.toString(),
                ))
            )
        }
    }
    val invalidscrapedBooks = buildList {
        repeat(9) {
            add(
                CollectedBookInfos.CollectedBook(BookInfo.ScrapedBookInfo(
                    price = "10.99",
                    authors = List(3) { index -> "Author #$index" },
                    detailUrl = "https://example.com/cover-detail-$it.jpg",
                    isbn = "ISBN-$it",
                    id = it.toString(),
                ))
            )
        }
    }
    val mixedscrapedBooks = buildList {
        repeat(9) {
            if (it % 2 == 0) {
                add(
                    CollectedBookInfos.CollectedBook(BookInfo.ScrapedBookInfo(
                        title = "Book Title ",
                        cover = "https://example.com/cover-$it.jpg",
                        description = "Description for book 0",
                        category = "Category 0",
                        price = "10.99",
                        authors = List(3) { index -> "Author #$index" },
                        detailUrl = "https://example.com/cover-detail-$it.jpg",
                        isbn = "ISBN-$it",
                        id = it.toString(),
                    ))
                )
            } else {
                add(
                    CollectedBookInfos.CollectedBook(BookInfo.ScrapedBookInfo(
                        price = "10.99",
                        authors = List(3) { index -> "Author #$index" },
                        detailUrl = "https://example.com/cover-detail-$it.jpg",
                        isbn = "ISBN-$it",
                        id = it.toString(),
                    ))
                )
            }
        }
    }

    Given("Scraped books with valid data") {
        val bookEntitiesSaver: BookEntitiesSaver = { BooksOperationResponse.Success }
        val booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        val collectedBooksIntegrationUseCase = createCollectedBooksIntegrationUseCase(
            collectedBookSaver = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report: ProcessReportModel =
                collectedBooksIntegrationUseCase(validscrapedBooks)
            Then("should return a process report with 9 success books") {
                report.bookProcessedCount shouldBeExactly 9
                report.bookProcessSuccessCount shouldBeExactly 9
                report.bookProcessFailureCount shouldBeExactly 0
                report.externalErrorsCount shouldBeExactly 0


            }
        }
    }
    Given("Scraped books with invalid data") {
        val bookEntitiesSaver: BookEntitiesSaver = { BooksOperationResponse.Success }
        val booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        val collectedBooksIntegrationUseCase = createCollectedBooksIntegrationUseCase(
            collectedBookSaver = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report: ProcessReportModel =
                collectedBooksIntegrationUseCase(invalidscrapedBooks)
            Then("should return a process report with 9 failed books") {
                report.bookProcessedCount shouldBeExactly 9
                report.bookProcessSuccessCount shouldBeExactly 0
                report.bookProcessFailureCount shouldBeExactly 9
                report.externalErrorsCount shouldBeExactly 0


            }
        }
    }

    Given("Scraped books with mixed valid and invalid data") {
        val bookEntitiesSaver: BookEntitiesSaver = { BooksOperationResponse.Success }
        val booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        val collectedBooksIntegrationUseCase = createCollectedBooksIntegrationUseCase(
            collectedBookSaver = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report: ProcessReportModel =
                collectedBooksIntegrationUseCase(mixedscrapedBooks)
            Then("should return a process report with 5 failed books and 4 success") {
                report.bookProcessedCount shouldBeExactly 9
                report.bookProcessSuccessCount shouldBeExactly 5
                report.bookProcessFailureCount shouldBeExactly 4
                report.externalErrorsCount shouldBeExactly 0


            }
        }


    }
    Given("Scraped books with valid data and erroneous dependencies") {
        val bookEntitiesSaver: BookEntitiesSaver = { Failure("Error on saving") }
        val booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        val collectedBooksIntegrationUseCase = createCollectedBooksIntegrationUseCase(
            collectedBookSaver = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("Exception thrown during book saving") {
            val report: ProcessReportModel =
                collectedBooksIntegrationUseCase(validscrapedBooks)
            Then("should return a process report with 1 external Error") {
                report.bookProcessedCount shouldBeExactly 1
                report.bookProcessSuccessCount shouldBeExactly 0
                report.bookProcessFailureCount shouldBeExactly 0
                report.externalErrorsCount shouldBeExactly 1


            }
        }
    }
})
