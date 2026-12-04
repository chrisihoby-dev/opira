package org.opira.book.adapters.inbound.service

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.bookResultToBookSearchResponse
import org.opira.bookapi.application.adapters.inbound.book.service.mappers.toBookDto
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse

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

/** The language a search list sends for a stored book that has [language]. */
private fun listedLanguage(language: String?): String? {
    val summary = BookSummaryItem(
        id = book.id,
        source = book.source,
        title = book.title,
        cover = book.cover,
        categories = emptyList(),
        isbn = book.isbn,
        authors = book.authors,
        publishedDate = null,
        pageCount = null,
        language = language,
    )
    val result = BookResult(listOf(summary), currentPage = 0, pageSize = 10, totalCount = 1, totalPages = 1, hasNext = false, hasPrevious = false)
    return (bookResultToBookSearchResponse(result) as BookSearchResponse).items.single().language
}

class BookDtoMappingTest : BehaviorSpec({

    Given("a stored book whose language is written the way a catalog wrote it") {
        When("it is mapped for the detail page and for a search list") {
            val forms = listOf("en", "eng", "English", "Spanish; Castilian", "Greek, Modern (1453-)", "pt-BR")
            val detail = forms.map { toBookDto(book.copy(language = it)).language }
            val listed = forms.map { language -> listedLanguage(language) }

            Then("both carry the same ISO 639-1 code") {
                detail shouldBe listOf("en", "en", "en", "es", "el", "pt")
                listed shouldBe detail
            }
        }

        When("the language is missing or cannot be told") {
            val unknown = listOf(null, "", "und", "mul")

            Then("no language is sent, and none is invented") {
                unknown.map { toBookDto(book.copy(language = it)).language } shouldBe listOf(null, null, null, null)
                unknown.map { listedLanguage(it) } shouldBe listOf(null, null, null, null)
            }
        }
    }

    Given("a stored book whose cover is a copy on the stack's storage") {
        val copy = "/storage/v1/object/public/images/books-cover/${"c".repeat(64)}.jpg"
        val link = "https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg"
        val summary = BookSummaryItem(
            id = book.id, source = book.source, title = book.title, cover = copy, categories = emptyList(),
            isbn = book.isbn, authors = book.authors, publishedDate = null, pageCount = null, originalCover = link,
        )
        val result = BookResult(listOf(summary), currentPage = 0, pageSize = 10, totalCount = 1, totalPages = 1, hasNext = false, hasPrevious = false)

        Then("the detail page and a search list both send the source's link next to the copy") {
            val detail = toBookDto(book.copy(cover = copy, originalCover = link))
            (detail.cover to detail.originalCover) shouldBe (copy to link)
            val listed = bookResultToBookSearchResponse(result).shouldBeInstanceOf<BookSearchResponse>().items.single()
            (listed.cover to listed.originalCover) shouldBe (copy to link)
        }
    }

    Given("a stored book") {
        When("its description was written by a model") {
            val dto = toBookDto(book.copy(provenance = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI, "AI (acme/model)"))))

            Then("the public record says so, and says nothing about which model") {
                dto.descriptionAiWritten shouldBe true
                dto.toString().contains("acme/model") shouldBe false
            }
        }

        When("its description came from a catalog, or from a person, or was marked only on another field") {
            val catalog = toBookDto(book.copy(provenance = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.LOOKUP, "Opira catalog (b1)"))))
            val person = toBookDto(book)
            val otherField = toBookDto(book.copy(provenance = mapOf(MissingField.COVER to FieldProvenance(FieldOrigin.AI))))

            Then("it is not labelled as AI-written") {
                catalog.descriptionAiWritten shouldBe false
                person.descriptionAiWritten shouldBe false
                otherField.descriptionAiWritten shouldBe false
            }
        }
    }
})
