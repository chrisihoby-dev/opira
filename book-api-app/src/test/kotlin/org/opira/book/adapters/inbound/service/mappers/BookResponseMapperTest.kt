package org.opira.book.adapters.inbound.service.mappers

import arrow.core.nonEmptyListOf
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.DefaultDomainBaseBookError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.response.BookProcessFailures
import org.opira.book.domain.model.book.response.BookProcessSuccess
import org.opira.book.domain.model.book.response.ExternalProcessError
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.mapBookErrorsToResponse
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.toBookResponse

class BookResponseMapperTest : BehaviorSpec({

    // Helper function to create a list of BookEntity objects
    fun createBookEntities(count: Int): List<BookEntity> = List(count) { index ->
        BookEntity(
            source = BookSource.Scrap,
            isbn = "ISBN-$index",
            title = "Book Title $index",
            coverImage = "https://example.com/cover-$index.jpg",
            description = "Description for book $index",
            categories = listOf("Category $index"),
            price = (10.99f + index),
            authors = listOf("Author $index"),
            id = "$index"
        )
    }

    Given("a toBookResponse function") {
        When("called with a successful BooksValidation") {
            val bookEntities = createBookEntities(3)
            val validationResult = BooksValidationResult.ValidationSuccess(bookEntities)

            Then("it should return a BookProcessSuccess with the correct count") {
                val result = toBookResponse(validationResult)
                result.shouldBeInstanceOf<BookProcessSuccess>()
                result.bookProcessCount shouldBe 3
            }
        }

        When("called with a failed BooksValidation containing DomainBookErrorWithId") {
            val errors = nonEmptyListOf(
                DomainBaseBookErrorWithId("1", "Invalid ISBN"),
                DomainBaseBookErrorWithId("1", "Missing title"),
                DomainBaseBookErrorWithId("2", "Price must be positive")
            )
            val validationResult = BooksValidationResult.ValidationFailure(errors)

            Then("it should return a BookProcessFailures with grouped errors by ID") {
                val result = toBookResponse(validationResult)
                result.shouldBeInstanceOf<BookProcessFailures>()
                val failures = result.failures
                failures.size shouldBe 2 // Should be grouped by ID (1 and 2)

                // Check first failure (ID: 1)
                val firstFailure = failures.find { it.bookId == "1" }
                firstFailure?.errors?.size shouldBe 2
                firstFailure?.errors?.map { it.message }?.toSet() shouldBe setOf("Invalid ISBN", "Missing title")

                // Check second failure (ID: 2)
                val secondFailure = failures.find { it.bookId == "2" }
                secondFailure?.errors?.size shouldBe 1
                secondFailure?.errors?.first()?.message shouldBe "Price must be positive"
            }
        }

        When("called with a failed BooksValidation containing DefaultDomainBookError") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                DefaultDomainBaseBookError("General validation error")
            )
            val validationResult = BooksValidationResult.ValidationFailure(errors)

            Then("it should return an ExternalProcessError with the correct message") {
                val result = toBookResponse(validationResult)
                result.shouldBeInstanceOf<ExternalProcessError>()
                result.error shouldBe "General validation error"
                result.cause shouldBe "Unknown error"
            }
        }

        When("called with a failed BooksValidation containing EncounteredExternalError") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                GenericExternalError("External service error", "Connection timeout")
            )
            val validationResult = BooksValidationResult.ValidationFailure(errors)

            Then("it should return an ExternalProcessError with the correct message and cause") {
                val result = toBookResponse(validationResult)
                result.shouldBeInstanceOf<ExternalProcessError>()
                result.error shouldBe "External service error"
                result.cause shouldBe "Connection timeout"
            }
        }
    }

    Given("a mapBookErrorsToResponse function") {
        When("called with a NonEmptyList of DomainBookErrorWithId") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                DomainBaseBookErrorWithId("1", "Invalid ISBN"),
                DomainBaseBookErrorWithId("1", "Missing title"),
                DomainBaseBookErrorWithId("2", "Price must be positive")
            )

            Then("it should return a BookProcessFailures with grouped errors by ID") {
                val result = mapBookErrorsToResponse()(errors)
                result.shouldBeInstanceOf<BookProcessFailures>()
                val failures = result.failures
                failures.size shouldBe 2 // Should be grouped by ID (1 and 2)

                // Check first failure (ID: 1)
                val firstFailure = failures.find { it.bookId == "1" }
                firstFailure?.errors?.size shouldBe 2
                firstFailure?.errors?.map { it.message }?.toSet() shouldBe setOf("Invalid ISBN", "Missing title")

                // Check second failure (ID: 2)
                val secondFailure = failures.find { it.bookId == "2" }
                secondFailure?.errors?.size shouldBe 1
                secondFailure?.errors?.first()?.message shouldBe "Price must be positive"
            }
        }

        When("called with a NonEmptyList containing DefaultDomainBookError") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                DefaultDomainBaseBookError("General validation error")
            )

            Then("it should return an ExternalProcessError with the correct message") {
                val result = mapBookErrorsToResponse()(errors)
                result.shouldBeInstanceOf<ExternalProcessError>()
                result.error shouldBe "General validation error"
                result.cause shouldBe "Unknown error"
            }
        }

        When("called with a NonEmptyList containing EncounteredExternalError") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                GenericExternalError("External service error", "Connection timeout")
            )

            Then("it should return an ExternalProcessError with the correct message and cause") {
                val result = mapBookErrorsToResponse()(errors)
                result.shouldBeInstanceOf<ExternalProcessError>()
                result.error shouldBe "External service error"
                result.cause shouldBe "Connection timeout"
            }
        }

        When("called with a NonEmptyList containing EncounteredExternalError with null cause") {
            val errors = nonEmptyListOf<BaseBookDomainError>(
                GenericExternalError("External service error", null)
            )

            Then("it should return an ExternalProcessError with the correct message and empty cause") {
                val result = mapBookErrorsToResponse()(errors)
                result.shouldBeInstanceOf<ExternalProcessError>()
                result.error shouldBe "External service error"
                result.cause shouldBe ""
            }
        }
    }
})

