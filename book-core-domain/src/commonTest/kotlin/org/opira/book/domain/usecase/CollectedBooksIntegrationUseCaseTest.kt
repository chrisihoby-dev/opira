package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.inbound.collection.IntegrationOutcome
import org.opira.book.application.ports.inbound.collection.invoke
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookMerger
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.collection.integrateCollectedBooks
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.model.CoverSource

import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.response.BooksOperationResponse.Failure
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.scraped.CollectionType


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
        collectedBookMerger: CollectedBookMerger,
        booksValidatorSaver: BooksValidationStorageUseCase,
        bookErrorsSaver: BookErrorsSaver,
        archiveCover: CoverArchiver = CoverArchiver { null },
        findCoverCopies: ArchivedCoverFinder = ArchivedCoverFinder { emptyMap() },
        copiedCoverSources: Set<CoverSource> = emptySet()
    ): CollectedBooksIntegrationUseCase = CollectedBooksIntegrationUseCase { books, _, authorsRequired ->
        integrateCollectedBooks(
            collectedBookMerger = collectedBookMerger,
            booksValidatorSaver = booksValidatorSaver,
            bookErrorsSaver = bookErrorsSaver,
            archiveCover = archiveCover,
            findCoverCopies = findCoverCopies,
            books = books,
            copiedCoverSources = copiedCoverSources,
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
            collectedBookMerger = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report = collectedBooksIntegrationUseCase(validscrapedBooks, CollectionType.SCRAPE).shouldBeInstanceOf<IntegrationOutcome.Integrated>().report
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
            collectedBookMerger = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report = collectedBooksIntegrationUseCase(invalidscrapedBooks, CollectionType.SCRAPE).shouldBeInstanceOf<IntegrationOutcome.Integrated>().report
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
            collectedBookMerger = {},
            booksValidatorSaver = booksValidationStorageUseCase,
            bookErrorsSaver = {}
        )

        When("All dependencies are valid") {
            val report = collectedBooksIntegrationUseCase(mixedscrapedBooks, CollectionType.SCRAPE).shouldBeInstanceOf<IntegrationOutcome.Integrated>().report
            Then("should return a process report with 5 failed books and 4 success") {
                report.bookProcessedCount shouldBeExactly 9
                report.bookProcessSuccessCount shouldBeExactly 5
                report.bookProcessFailureCount shouldBeExactly 4
                report.externalErrorsCount shouldBeExactly 0


            }
        }


    }
    Given("a batch in which the source gave a valid book and a refused book twice, as pages that overlap do") {
        val integrate = createCollectedBooksIntegrationUseCase(
            collectedBookMerger = {},
            booksValidatorSaver = createBooksValidationStorageUseCase { BooksOperationResponse.Success },
            bookErrorsSaver = {}
        )
        val valid = validscrapedBooks.first()
        val (refused, otherRefused) = invalidscrapedBooks.takeLast(2)

        When("the batch is integrated") {
            val report = integrate(listOf(valid, refused, otherRefused, valid, refused), CollectionType.SCRAPE)
                .shouldBeInstanceOf<IntegrationOutcome.Integrated>().report

            Then("a refused book counts each time it was read, like a valid one, so the counts add up to the batch") {
                report.bookProcessSuccessCount shouldBeExactly 2
                report.bookProcessFailureCount shouldBeExactly 3
                report.bookProcessedCount shouldBeExactly 5
                report.externalErrorsCount shouldBeExactly 0
            }
        }
    }
    Given("valid books and a page that failed, while the books cannot be saved") {
        var saved = emptyList<BookEntity>()
        var databaseIsDown = true
        val recordedFailures = mutableListOf<BaseBookDomainError>()
        val integrate = createCollectedBooksIntegrationUseCase(
            collectedBookMerger = {},
            booksValidatorSaver = createBooksValidationStorageUseCase { entities ->
                if (databaseIsDown) Failure("down") else BooksOperationResponse.Success.also { saved = entities }
            },
            bookErrorsSaver = { recordedFailures += it },
        )
        val batch = validscrapedBooks + CollectedBookInfos.BookPageError("bad page", "https://example.com/broken")

        When("the batch is integrated") {
            val outcome = integrate(batch, CollectionType.SCRAPE)

            Then("it is not taken for saved, and leaves no failure behind") {
                outcome shouldBe IntegrationOutcome.NotSaved
                recordedFailures.shouldBeEmpty()
            }
        }

        When("the database is back and the same batch is sent again") {
            databaseIsDown = false
            val report = integrate(batch, CollectionType.SCRAPE).shouldBeInstanceOf<IntegrationOutcome.Integrated>().report

            Then("the books are saved, and the failed page is recorded and counted once") {
                saved.size shouldBeExactly 9
                report.bookProcessSuccessCount shouldBeExactly 9
                report.externalErrorsCount shouldBeExactly 1
                recordedFailures shouldContainExactly listOf(PageParsingError("bad page", "https://example.com/broken"))
            }
        }
    }

    Given("a collected Gutenberg book whose source's covers are copied") {
        val link = "https://www.gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg"
        val path = "/storage/v1/object/public/images/books-cover/${"a".repeat(64)}.jpg"
        val book = CollectedBookInfos.CollectedBook(BookInfo.ScrapedBookInfo(
            id = "1342",
            title = "Pride and Prejudice",
            cover = link,
            description = "A novel of manners.",
            category = "Fiction",
            price = "10.99",
            authors = listOf("Jane Austen"),
            detailUrl = "https://www.gutenberg.org/ebooks/1342",
            isbn = "1342",
        ))
        val collectedRecords = mutableListOf<CollectedBookInfos.CollectedBook>()
        val savedBooks = mutableListOf<BookEntity>()
        val integrate = createCollectedBooksIntegrationUseCase(
            collectedBookMerger = { collectedRecords += it },
            booksValidatorSaver = createBooksValidationStorageUseCase { entities ->
                savedBooks += entities
                BooksOperationResponse.Success
            },
            bookErrorsSaver = {},
            archiveCover = { copied -> if (copied == link) path else null },
            copiedCoverSources = setOf(CoverSource.GUTENBERG),
        )

        When("it is integrated") {
            val report = integrate(listOf(book), CollectionType.SCRAPE).shouldBeInstanceOf<IntegrationOutcome.Integrated>().report

            Then("the collected record and the saved book both have the copy, and the record keeps the link") {
                report.bookProcessSuccessCount shouldBeExactly 1
                collectedRecords.map { it.bookInfo.cover to it.bookInfo.originalCover } shouldContainExactly
                    listOf(path to link)
                savedBooks.map { it.coverImage } shouldContainExactly listOf(path)
            }
        }
    }
})
