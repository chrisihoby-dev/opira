package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.model.BookItem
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

private fun bookWithIsbn(isbn: String?) = BookItem(
    id = "1",
    source = "API",
    title = "A Title",
    price = null,
    cover = null,
    categories = emptyList(),
    description = null,
    isbn = isbn,
    createdAt = null,
    updatedAt = null,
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

    Given("a book on its own page") {
        Then("its line is the one of the list") {
            bookWithIsbn(null).factsLine() shouldBe book.factsLine()
        }

        When("the source gave an ISBN") {
            Then("it is shown without its hyphens, spaces or label") {
                bookWithIsbn("9780306406157").shownIsbn() shouldBe "9780306406157"
                bookWithIsbn("978-3-16-148410-0").shownIsbn() shouldBe "9783161484100"
                bookWithIsbn("ISBN 0 306 40615 2").shownIsbn() shouldBe "0306406152"
                bookWithIsbn("316148410x").shownIsbn() shouldBe "316148410X"
            }
        }

        When("the number is not an ISBN") {
            Then("it is not shown as one") {
                bookWithIsbn("1342").shownIsbn() shouldBe null
                bookWithIsbn("9780306406158").shownIsbn() shouldBe null
                bookWithIsbn("0306406153").shownIsbn() shouldBe null
                bookWithIsbn("9770306406157").shownIsbn() shouldBe null
                bookWithIsbn("  ").shownIsbn() shouldBe null
                bookWithIsbn(null).shownIsbn() shouldBe null
            }
        }
    }
})
