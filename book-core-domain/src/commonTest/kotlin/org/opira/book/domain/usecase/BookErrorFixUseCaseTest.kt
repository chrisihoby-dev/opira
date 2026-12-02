package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.application.usecase.errorFixer.proposeBookFix
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.missingFields
import org.opira.book.domain.model.book.model.toValidIsbnOrNull
import org.opira.book.domain.model.book.scraped.BookInfo

private const val VALID_ISBN_13 = "9780306406157"
private const val GUTENBERG_URL = "https://www.gutenberg.org/ebooks/1342"
private const val EXTERNAL_FAILURE_CODE = 502
private val AI_PROVENANCE = FieldProvenance(FieldOrigin.AI)
private val noLookup = BookMetadataLookup { LookupResult() }

private val completeBook = BookToFix(
    id = "1",
    title = "A Title",
    cover = "https://example.com/book.png",
    description = "A description.",
    isbn = VALID_ISBN_13,
    authors = listOf("An Author"),
)

/** A filler that records what it was asked for and answers with [answer]. */
private class RecordingFiller(private val answer: FillerResponse) : MissingFieldsFiller {
    var asked: Set<MissingField>? = null
    override suspend fun invoke(book: BookToFix, missing: Set<MissingField>): FillerResponse {
        asked = missing
        return answer
    }
}

private suspend fun propose(book: BookToFix, filler: MissingFieldsFiller): BookFixResponse =
    proposeBookFix(book = book, lookup = noLookup, fill = filler)

class BookErrorFixUseCaseTest : BehaviorSpec({

    Given("a stored book that is missing its description and authors") {
        val book = completeBook.copy(description = null, authors = emptyList())

        When("the filler answers with valid values") {
            val filler = RecordingFiller(FillerResponse.Suggestion(description = "Written text", authors = listOf(" Ann Lee ", "")))
            val response = propose(book, filler)

            Then("only the missing fields are asked for") {
                filler.asked shouldBe setOf(MissingField.DESCRIPTION, MissingField.AUTHORS)
            }

            Then("both are proposed, flagged as written by the AI, and nothing else changes") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.description shouldBe "Written text"
                    it.proposal.book.authors shouldBe listOf("Ann Lee")
                    it.proposal.book.title shouldBe "A Title"
                    it.proposal.filled shouldBe mapOf(
                        MissingField.DESCRIPTION to AI_PROVENANCE,
                        MissingField.AUTHORS to AI_PROVENANCE,
                    )
                    it.proposal.stillMissing shouldBe emptySet()
                }
            }
        }

        When("the filler also returns values for fields nobody asked about") {
            val response = propose(
                book,
                RecordingFiller(FillerResponse.Suggestion(title = "Hijacked", isbn = "9780131103627", description = "Real text", authors = listOf("A B"))),
            )

            Then("they are ignored: a stored title and ISBN are never overwritten") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.title shouldBe "A Title"
                    it.proposal.book.isbn shouldBe VALID_ISBN_13
                }
            }
        }

        When("the filler answers for the description only") {
            val response = propose(book, RecordingFiller(FillerResponse.Suggestion(description = "Text")))

            Then("the proposal is partial and lists what is still missing") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.stillMissing shouldBe setOf(MissingField.AUTHORS)
                }
            }
        }

        When("the filler answers with blanks only") {
            val response = propose(book, RecordingFiller(FillerResponse.Suggestion(description = "  ", authors = listOf(" "))))

            Then("there is no usable suggestion") {
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> { it.reason shouldBe NoProposalReason.NO_USABLE_SUGGESTION }
            }
        }

        When("the filler fails") {
            val response = propose(book, RecordingFiller(FillerResponse.Failure(EXTERNAL_FAILURE_CODE, "provider down")))

            Then("the failure is reported as external") {
                response.shouldBeInstanceOf<BookFixResponse.ExternalFailure> {
                    it.failureType shouldBe EXTERNAL_FAILURE_CODE.toString()
                    it.failureMessage shouldBe "provider down"
                }
            }
        }
    }

    Given("the ISBN is missing") {
        val book = completeBook.copy(isbn = null)

        When("the filler invents an ISBN that fails the checksum") {
            val response = propose(book, RecordingFiller(FillerResponse.Suggestion(isbn = "9781617297095")))

            Then("it is rejected with a warning and nothing is proposed") {
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> {
                    it.reason shouldBe NoProposalReason.NO_USABLE_SUGGESTION
                    it.warnings.single() shouldContain "ISBN rejected"
                }
            }
        }

        When("the filler returns a valid ISBN-13 with hyphens") {
            val response = propose(book, RecordingFiller(FillerResponse.Suggestion(isbn = "ISBN 978-0-306-40615-7")))

            Then("the canonical ISBN is proposed and flagged as written by the AI") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.isbn shouldBe VALID_ISBN_13
                    it.proposal.filled shouldBe mapOf(MissingField.ISBN to AI_PROVENANCE)
                }
            }
        }
    }

    Given("a rejected value next to a valid one") {
        val book = completeBook.copy(isbn = null, description = null)

        When("the ISBN is invalid but the description is fine") {
            val response = propose(book, RecordingFiller(FillerResponse.Suggestion(isbn = "not an isbn", description = "Text")))

            Then("the description is still proposed and the rejection is reported") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.filled.keys shouldBe setOf(MissingField.DESCRIPTION)
                    it.proposal.stillMissing shouldBe setOf(MissingField.ISBN)
                    it.proposal.warnings.single() shouldContain "ISBN rejected"
                }
            }
        }
    }

    Given("a book whose only missing field is the cover") {
        val book = completeBook.copy(cover = null)
        val filler = RecordingFiller(FillerResponse.Suggestion(description = "ignored"))

        When("a proposal is requested") {
            val response = propose(book, filler)

            Then("the model is not called: a cover never comes from a language model") {
                filler.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> {
                    it.reason shouldBe NoProposalReason.NOT_FIXABLE
                    it.stillMissing shouldBe setOf(MissingField.COVER)
                    it.warnings.single() shouldContain "Cover not found"
                }
            }
        }
    }

    Given("a book missing both its cover and its description") {
        val book = completeBook.copy(cover = null, description = null)
        val filler = RecordingFiller(FillerResponse.Suggestion(description = "Text"))

        When("a proposal is requested") {
            val response = propose(book, filler)

            Then("the cover is not asked for and stays listed as missing") {
                filler.asked shouldBe setOf(MissingField.DESCRIPTION)
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.stillMissing shouldBe setOf(MissingField.COVER)
                }
            }
        }
    }

    Given("a Project Gutenberg book without authors") {
        val book = completeBook.copy(authors = emptyList(), detailUrl = GUTENBERG_URL)
        val filler = RecordingFiller(FillerResponse.Suggestion(authors = listOf("Made Up")))

        When("a proposal is requested") {
            val response = propose(book, filler)

            Then("authors are not invented: the model is not called") {
                filler.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> {
                    it.reason shouldBe NoProposalReason.NOT_FIXABLE
                    it.warnings.single() shouldContain "anonymous"
                }
            }
        }
    }

    Given("a book with nothing missing") {
        val filler = RecordingFiller(FillerResponse.Suggestion())

        When("a proposal is requested") {
            val response = propose(completeBook, filler)

            Then("nothing is asked and nothing is proposed") {
                filler.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> { it.reason shouldBe NoProposalReason.NOTHING_MISSING }
            }
        }
    }

    Given("a record with neither a title nor a valid ISBN") {
        val filler = RecordingFiller(FillerResponse.Suggestion(title = "Guess"))
        val gutenbergEbookNumber = BookToFix(id = "1", isbn = "1342")

        When("a proposal is requested") {
            val response = propose(gutenbergEbookNumber, filler)

            Then("there is nothing to search with, so the model is not called") {
                filler.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> { it.reason shouldBe NoProposalReason.INSUFFICIENT_DATA }
            }
        }
    }

    Given("the checksum rules for ISBNs") {
        Then("valid ISBN-10 and ISBN-13 are accepted in any common spelling") {
            "0-306-40615-2".toValidIsbnOrNull() shouldBe "0306406152"
            "080442957X".toValidIsbnOrNull() shouldBe "080442957X"
            "080442957x".toValidIsbnOrNull() shouldBe "080442957X"
            "978 0 306 40615 7".toValidIsbnOrNull() shouldBe "9780306406157"
            "ISBN-13: 978-0-306-40615-7".toValidIsbnOrNull() shouldBe "9780306406157"
        }

        Then("a wrong check digit, a wrong length, a wrong prefix or letters are rejected") {
            listOf("0306406153", "9780306406158", "12345", "1342", "9770306406153", "97803064061AB", "").forEach {
                it.toValidIsbnOrNull() shouldBe null
            }
        }
    }

    Given("the triage and the ingestion validation") {
        Then("they agree on which mandatory fields are missing, for every combination") {
            val fields = listOf(MissingField.TITLE, MissingField.COVER, MissingField.DESCRIPTION, MissingField.ISBN, MissingField.AUTHORS)
            repeat(1 shl fields.size) { mask ->
                val absent = fields.filterIndexed { index, _ -> mask and (1 shl index) != 0 }.toSet()
                fun <T> keep(field: MissingField, value: T, empty: T): T = if (field in absent) empty else value
                val book = BookToFix(
                    id = "1",
                    title = keep(MissingField.TITLE, "T", null),
                    cover = keep(MissingField.COVER, "https://example.com/c.png", null),
                    description = keep(MissingField.DESCRIPTION, "D", null),
                    isbn = keep(MissingField.ISBN, VALID_ISBN_13, null),
                    authors = keep(MissingField.AUTHORS, listOf("A"), emptyList()),
                )
                book.missingFields() shouldBe absent

                val validation = validateBooks(
                    listOf(
                        BookInfo.ScrapedBookInfo(
                            id = "1",
                            title = book.title,
                            cover = book.cover,
                            description = book.description,
                            isbn = book.isbn,
                            authors = book.authors,
                        ),
                    ),
                    authorsRequired = true,
                )
                (validation is BooksValidationResult.ValidationSuccess) shouldBe absent.isEmpty()
            }
        }

        Then("a cover with a script scheme counts as a missing cover") {
            completeBook.copy(cover = "javascript:alert(1)").missingFields() shouldBe setOf(MissingField.COVER)
        }
    }
})
