package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.model.BookSummaryItem

private val book = BookSummaryItem(
    id = "1",
    source = "API",
    title = "A Title",
    cover = null,
    categories = emptyList(),
    isbn = null,
    authors = listOf("An Author"),
    publishedDate = "1865-11-26",
    pageCount = 96,
    language = "en",
)

// The web app's book-facts.utils.spec.ts holds the same cases.
class BookFactsTest : BehaviorSpec({

    Given("a book in a list") {
        When("everything is known") {
            Then("the line gives the year, the length and the language, in this order") {
                book.factsLine() shouldBe "1865 · 96 pages · English"
            }
        }

        When("something is not known") {
            Then("it is left out, with no dash and no lonely separator") {
                book.copy(publishedDate = null).factsLine() shouldBe "96 pages · English"
                book.copy(pageCount = null).factsLine() shouldBe "1865 · English"
                book.copy(language = null).factsLine() shouldBe "1865 · 96 pages"
                book.copy(publishedDate = null, pageCount = null, language = null).factsLine() shouldBe ""
            }
        }

        When("a value is a defect of the source") {
            Then("it counts as not known") {
                book.copy(publishedDate = "1111", pageCount = 0, language = "").factsLine() shouldBe ""
                book.copy(publishedDate = "n.d.", pageCount = -4, language = "und").factsLine() shouldBe ""
            }
        }

        When("the date is written the other way round") {
            Then("the year is still found") {
                book.copy(publishedDate = "May 1, 2004").factsLine() shouldBe "2004 · 96 pages · English"
            }
        }

        When("it has a single page") {
            Then("the word is singular") {
                book.copy(pageCount = 1).factsLine() shouldBe "1865 · 1 page · English"
            }
        }
    }
})
