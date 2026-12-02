package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField

private val book = BookItem(
    id = "1",
    source = "API",
    title = "A Title",
    price = null,
    cover = "https://img/cover.jpg",
    categories = emptyList(),
    description = "A description.",
    isbn = "9780306406157",
    createdAt = null,
    updatedAt = null,
    authors = listOf("An Author"),
    publishedDate = null,
    pageCount = null,
    language = "en",
)

private val writtenByAi = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI))

class BookDescriptionNoteTest : BehaviorSpec({

    Given("a book whose description was written by a model") {
        val aiBook = book.copy(provenance = writtenByAi)

        When("the note is asked for") {
            Then("it says so, in the words the web app uses") {
                aiBook.descriptionNote() shouldBe "Summary written by AI, not verified"
            }
        }

        When("the description is blank, so nothing is shown to label") {
            Then("there is no note") {
                aiBook.copy(description = "  ").descriptionNote() shouldBe null
                aiBook.copy(description = null).descriptionNote() shouldBe null
            }
        }
    }

    Given("a book whose description a person or a catalog wrote, or whose cover was marked") {
        When("the note is asked for") {
            Then("there is none") {
                book.descriptionNote() shouldBe null
                book.copy(provenance = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.LOOKUP))).descriptionNote() shouldBe null
                book.copy(provenance = mapOf(MissingField.COVER to FieldProvenance(FieldOrigin.AI))).descriptionNote() shouldBe null
            }
        }
    }
})
