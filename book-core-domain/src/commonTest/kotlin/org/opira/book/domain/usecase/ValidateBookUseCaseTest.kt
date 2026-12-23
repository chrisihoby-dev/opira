package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.scraped.BookInfo

class ValidateBookUseCaseTest : BehaviorSpec({
    // Mock dependencies
    var bookEntitiesSaver: BookEntitiesSaver

    lateinit var booksValidationStorageUseCase: BooksValidationStorageUseCase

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

    // Helper function to create a valid CollectedBook
    fun createValidCollectedBook(
        isbn: String = "1234567890",
        title: String = "A Great Book",
        authors: List<String>? = listOf("Author One"),
        id: String = "1",
    ) = BookInfo.ScrapedBookInfo(
        isbn = isbn,
        title = title,
        cover = "https://example.com/cover.jpg",
        description = "An amazing tale of adventure.",
        category = "Fiction, Adventure",
        price = "19.99",
        authors = authors,
        id = id
    )

    Given("a list of valid CollectedBook objects fo ior") {
        val collectedBooks = listOf(
            createValidCollectedBook(isbn = "1234567890", title = "Book 1", id = "1"),
            createValidCollectedBook(isbn = "0987654321", title = "Book 2", id = "2")
        )
        bookEntitiesSaver = { BooksOperationResponse.Success }
        booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)
        var errorsSavingCalled = false

        When("createAndSaveBooksIor is called with authorsRequired=false") {
            Then("it should return a Right with a list of BookEntity objects") {
                // Mock the saveBooks operation to succeed

                // Act
                val result = booksValidationStorageUseCase(
                    bookInfos = collectedBooks,
                    authorsRequired = false,
                    bookErrorsSaver = { errorsSavingCalled = true }
                )
                // Assert
                result.shouldBeInstanceOf<BooksValidationResult.ValidationSuccess>()

                errorsSavingCalled shouldBe false
            }
        }
    }

    Given("a list with some invalid and valid CollectedBook objects for Ior") {
        val collectedBooks = listOf(
            createValidCollectedBook(isbn = "1234567890", title = "Valid Book", id = "1"),
            createValidCollectedBook(isbn = "", title = "Invalid Book", id = "2") // Missing ISBN
        )
        var errorsSavingCalled = false
        bookEntitiesSaver = { BooksOperationResponse.Success }
        booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        When("createAndSaveBooks is called") {
            Then("it should return Both with errors and success") {

                val result =
                    booksValidationStorageUseCase(
                        bookInfos = collectedBooks,
                        authorsRequired = false,
                        bookErrorsSaver = { errorsSavingCalled = true }
                    )
                // Assert
                result.shouldBeInstanceOf<BooksValidationResult.PartialValidationSuccess>()
                result.books.size shouldBe 1
                result.errors.size shouldBe 1
                errorsSavingCalled shouldBe true
            }
        }
    }

    Given("a list with some invalid  objects for Ior") {
        val collectedBooks = listOf(
            createValidCollectedBook(isbn = "1234567890", title = "", id = "1"), // Missing Title
            createValidCollectedBook(isbn = "", title = "Invalid Book", id = "2") // Missing ISBN
        )
        var errorsSavingCalled = false
        bookEntitiesSaver = { BooksOperationResponse.Success }
        booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)

        When("createAndSaveBooks is called") {
            Then("it should return left") {

                val result =
                    booksValidationStorageUseCase(
                        bookInfos = collectedBooks,
                        authorsRequired = false,
                        bookErrorsSaver = { errorsSavingCalled = true }
                    )
                // Assert
                result.shouldBeInstanceOf<BooksValidationResult.ValidationFailure>()
                errorsSavingCalled shouldBe true
            }
        }
    }

    Given("a list of valid CollectedBook objects fo ior and failed entity saving") {
        val collectedBooks = listOf(
            createValidCollectedBook(isbn = "1234567890", title = "Book 1", id = "1"),
            createValidCollectedBook(isbn = "0987654321", title = "Book 2", id = "2")
        )
        bookEntitiesSaver = { BooksOperationResponse.Failure("Failed to save") }

        booksValidationStorageUseCase = createBooksValidationStorageUseCase(bookEntitiesSaver)
        var errorsSavingCalled = false

        When("createAndSaveBooksIor is called with ") {
            Then("it should return a Left with the error") {
                // Mock the saveBooks operation to succeed

                // Act
                val result = booksValidationStorageUseCase(
                    bookInfos = collectedBooks,
                    authorsRequired = false,
                    bookErrorsSaver = { errorsSavingCalled = true }
                )
                // Assert
                result.shouldBeInstanceOf<BooksValidationResult.ValidationFailure>()

                errorsSavingCalled shouldBe false

                result.errors.size shouldBe 1
                result.errors.first().shouldBeInstanceOf<EncounteredExternalError> {
                    it.message shouldBe "Failed to save"
                }
            }
        }
    }


})
