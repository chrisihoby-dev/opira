package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo

private fun completeBook() = ScrapedBookInfo(
    id = "1",
    isbn = "9780306406157",
    title = "A title",
    cover = "https://example.com/cover.jpg",
    description = "A description",
    category = "Fiction",
    price = "10.00",
    authors = listOf("An Author"),
)

private fun ScrapedBookInfo.without(field: MissingField): ScrapedBookInfo = when (field) {
    MissingField.TITLE -> copy(title = null)
    MissingField.COVER -> copy(cover = null)
    MissingField.DESCRIPTION -> copy(description = null)
    MissingField.ISBN -> copy(isbn = null)
    MissingField.AUTHORS -> copy(authors = emptyList())
}

class ValidationMessagesTest : BehaviorSpec({
    Given("a complete book with one mandatory field removed") {
        MissingField.entries.forEach { field ->
            When("the ${field.key} is missing") {
                val result = validateBooks(listOf(completeBook().without(field)), authorsRequired = true)
                val messages = result.shouldBeInstanceOf<ValidationFailure>().errors.all
                    .filterIsInstance<DomainBaseBookErrorWithId>().map { it.message }

                Then("the validation stores exactly the message the filter looks for, and it maps back to the field") {
                    messages shouldContainExactly listOf(field.validationMessage)
                    missingFieldsOf(messages) shouldBe setOf(field)
                }
            }
        }
    }

    Given("stored messages that do not report a missing field") {
        When("they are an invalid link or a price") {
            Then("they map to no field") {
                missingFieldsOf(
                    listOf(
                        "Cover Image URL must use http or https scheme",
                        "Download link for EPUB3 must use http or https scheme",
                        "Price should be positive (0.0)",
                    )
                ) shouldBe emptySet()
            }
        }
    }

    Given("several stored messages") {
        When("a record lacks a description and an ISBN") {
            Then("both fields are reported, whatever the order") {
                missingFieldsOf(listOf(ValidationMessages.ISBN_MISSING, ValidationMessages.DESCRIPTION_MISSING)) shouldBe
                    setOf(MissingField.DESCRIPTION, MissingField.ISBN)
            }
        }
    }

    Given("the API names of the fields") {
        When("they are parsed") {
            Then("each field is found by its key, ignoring case and spaces, and an unknown name is refused") {
                MissingField.entries.forEach { MissingField.fromKey(it.key) shouldBe it }
                MissingField.fromKey("  Description ") shouldBe MissingField.DESCRIPTION
                MissingField.fromKey("price") shouldBe null
                MissingField.fromKey("") shouldBe null
            }
        }
    }
})
