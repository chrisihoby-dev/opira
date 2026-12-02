package org.opira.book.infrastructure.seed

import arrow.core.nonEmptyListOf
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.bookapi.infrastructure.seed.CatalogSeedBootstrapper
import org.opira.bookapi.infrastructure.seed.CatalogSeedOutcome
import org.opira.bookapi.infrastructure.seed.IsCatalogSeeded
import org.opira.bookapi.infrastructure.seed.MarkCatalogSeeded
import org.opira.bookapi.infrastructure.seed.SeedBook
import org.opira.bookapi.infrastructure.seed.SeedCatalog
import org.opira.bookapi.infrastructure.seed.seedCatalog
import org.opira.bookapi.infrastructure.seed.toBookInfo
import org.opira.common.utils.scrapedBookId

private const val SUMMARY_SOURCE = "Project Gutenberg (automatically generated summary)"
private const val FIRST_BOOK = 1342
private const val SECOND_BOOK = 11

private fun book(id: Int, title: String = "Title $id") = SeedBook(
    gutenbergId = id,
    title = title,
    authors = listOf("Author $id"),
    description = "Description $id",
    descriptionSource = SUMMARY_SOURCE,
    categories = listOf("Novels", "Romance"),
    language = "en",
    cover = "https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg",
    downloadLinks = mapOf("EPUB" to "https://www.gutenberg.org/ebooks/$id.epub3.images"),
)

private val catalog = SeedCatalog(source = "a test", books = listOf(book(FIRST_BOOK), book(SECOND_BOOK)))

/** What the fake storage saw, and what it was told to answer. */
private class FakeSave(private val answer: (List<BookInfo>) -> BooksValidationResult = { BooksValidationResult.ValidationSuccess(emptyList()) }) {
    var calls = 0
    var infos: List<BookInfo> = emptyList()
    var authorsRequired: Boolean? = null

    val useCase = BooksValidationStorageUseCase { bookInfos, required, errorsSaver ->
        calls++
        infos = bookInfos
        authorsRequired = required
        val result = answer(bookInfos)
        if (result is BooksValidationResult.PartialValidationSuccess) errorsSaver(result.errors)
        result
    }
}

class CatalogSeederTest : BehaviorSpec({

    Given("a seed book") {
        val info = book(FIRST_BOOK).toBookInfo()

        Then("it is the record a collection of Gutendex would produce: same id, ISBN field and page address") {
            info.id shouldBe scrapedBookId("https://www.gutenberg.org/ebooks/1342")
            info.isbn shouldBe "1342"
            info.detailUrl shouldBe "https://www.gutenberg.org/ebooks/1342"
            info.category shouldBe "Novels,Romance"
            info.authors shouldBe listOf("Author 1342")
            info.downloadLinks shouldBe mapOf("EPUB" to "https://www.gutenberg.org/ebooks/1342.epub3.images")
        }

        Then("its summary is marked as written by AI, with its source") {
            info.provenance shouldBe mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI, SUMMARY_SOURCE))
        }
    }

    Given("a database that was never seeded") {
        When("every book is saved") {
            var marked = 0
            val save = FakeSave()

            val outcome = seedCatalog(
                catalog = catalog,
                isSeeded = IsCatalogSeeded { false },
                markSeeded = MarkCatalogSeeded { marked++ },
                saveBooks = save.useCase,
            )

            Then("the books go through the validated save path, authors required, and the marker is written once") {
                outcome.shouldBeInstanceOf<CatalogSeedOutcome.Seeded>()
                save.calls shouldBe 1
                save.authorsRequired shouldBe true
                save.infos.map { it.isbn } shouldBe listOf("1342", "11")
                marked shouldBe 1
            }
        }

        When("one book is refused") {
            var marked = 0
            val refusal = nonEmptyListOf(DomainBaseBookErrorWithId("record-11", "Title should be provided"))
            val save = FakeSave { BooksValidationResult.PartialValidationSuccess(emptyList(), refusal) }

            val outcome = seedCatalog(
                catalog = catalog,
                isSeeded = IsCatalogSeeded { false },
                markSeeded = MarkCatalogSeeded { marked++ },
                saveBooks = save.useCase,
            )

            Then("nothing is marked, so the next start tries again, and the outcome names the record") {
                outcome.shouldBeInstanceOf<CatalogSeedOutcome.Failed>().reason shouldContain "record-11"
                marked shouldBe 0
            }
        }

        When("every book is refused") {
            var marked = 0
            val save = FakeSave {
                BooksValidationResult.ValidationFailure(nonEmptyListOf(DomainBaseBookErrorWithId("record-1", "Cover should be provided")))
            }

            val outcome = seedCatalog(
                catalog = catalog,
                isSeeded = IsCatalogSeeded { false },
                markSeeded = MarkCatalogSeeded { marked++ },
                saveBooks = save.useCase,
            )

            Then("it fails and nothing is marked") {
                outcome.shouldBeInstanceOf<CatalogSeedOutcome.Failed>()
                marked shouldBe 0
            }
        }
    }

    Given("a database that was already seeded") {
        When("the seed is applied again") {
            var marked = 0
            val save = FakeSave()

            val outcome = seedCatalog(
                catalog = catalog,
                isSeeded = IsCatalogSeeded { true },
                markSeeded = MarkCatalogSeeded { marked++ },
                saveBooks = save.useCase,
            )

            Then("nothing is saved, so later edits of the books are never overwritten") {
                outcome shouldBe CatalogSeedOutcome.AlreadySeeded
                save.calls shouldBe 0
                marked shouldBe 0
            }
        }
    }

    Given("the startup wrapper") {
        When("saving fails with an unexpected error") {
            val outcome = CatalogSeedBootstrapper.bootstrap(
                isSeeded = IsCatalogSeeded { false },
                markSeeded = MarkCatalogSeeded { },
                saveBooks = BooksValidationStorageUseCase { _, _, _ -> error("Mongo is down") },
                catalog = catalog,
            )

            Then("it does not fail the application: it reports a failure that names the error") {
                outcome.shouldBeInstanceOf<CatalogSeedOutcome.Failed>().reason shouldContain "Mongo is down"
            }
        }

        When("the application is shutting down while it seeds") {
            Then("the cancellation goes through instead of being reported as a failure") {
                shouldThrow<CancellationException> {
                    CatalogSeedBootstrapper.bootstrap(
                        isSeeded = IsCatalogSeeded { false },
                        markSeeded = MarkCatalogSeeded { },
                        saveBooks = BooksValidationStorageUseCase { _, _, _ -> throw CancellationException("shutdown") },
                        catalog = catalog,
                    )
                }
            }
        }
    }
})
