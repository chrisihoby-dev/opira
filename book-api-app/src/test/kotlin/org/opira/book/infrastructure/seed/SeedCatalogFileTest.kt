package org.opira.book.infrastructure.seed

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import java.net.URI
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.usecase.book.validateBooks
import org.opira.bookapi.infrastructure.seed.loadSeedCatalog
import org.opira.bookapi.infrastructure.seed.toBookInfo

private const val MIN_BOOKS = 30
private const val GUTENBERG_HOST = "www.gutenberg.org"

/** The real bundled file (`src/main/resources/seed/catalog.json`), not a fixture: this is what a visitor's first start loads. */
class SeedCatalogFileTest : BehaviorSpec({

    val catalog = loadSeedCatalog()

    Given("the bundled catalogue") {
        Then("it says where its data comes from, and holds about thirty books") {
            catalog.source shouldStartWith "Project Gutenberg"
            catalog.books shouldHaveAtLeastSize MIN_BOOKS
        }

        Then("no book is listed twice") {
            catalog.books.map { it.gutenbergId }.distinct().size shouldBe catalog.books.size
        }

        Then("every book is complete: title, authors, summary with its source, language and categories") {
            catalog.books.forEach { book ->
                book.title.isNotBlank() shouldBe true
                book.authors.isNotEmpty() shouldBe true
                book.authors.all { it.isNotBlank() } shouldBe true
                book.description.isNotBlank() shouldBe true
                book.descriptionSource.isNotBlank() shouldBe true
                book.language.length shouldBe 2
                book.categories.isNotEmpty() shouldBe true
            }
        }

        Then("no category contains a comma, which would split it in two when the categories are stored") {
            catalog.books.flatMap { it.categories }.none { ',' in it } shouldBe true
        }

        Then("the cover and every download are https addresses on gutenberg.org") {
            catalog.books.forEach { book ->
                val addresses = listOf(book.cover) + book.downloadLinks.values
                addresses.forEach { address ->
                    URI(address).scheme shouldBe "https"
                    URI(address).host shouldBe GUTENBERG_HOST
                }
                book.downloadLinks.isNotEmpty() shouldBe true
                book.downloadLinks.keys.forEach { it shouldBeIn listOf("EPUB", "Kindle", "HTML", "Plain text") }
            }
        }
    }

    Given("the bundled catalogue and the real validation") {
        When("every book is validated, authors required") {
            val result = validateBooks(catalog.books.map { it.toBookInfo() }, authorsRequired = true)

            Then("every book is valid, so the seed never lands a record in the triage") {
                result.shouldBeInstanceOf<BooksValidationResult.ValidationSuccess>().books.size shouldBe catalog.books.size
            }
        }
    }
})
