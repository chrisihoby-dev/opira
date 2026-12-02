package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.usecase.errorFixer.proposeBookFix
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull

private const val ISBN_13 = "9780306406157"
private const val ISBN_10_OF_SAME_BOOK = "0306406152"
private const val OTHER_ISBN = "9780131103627"
private const val EXTERNAL_FAILURE_CODE = 502

private val storedBook = BookToFix(
    id = "OL1W",
    title = "The Great Experiment",
    cover = "https://example.com/stored.png",
    description = "A description.",
    isbn = ISBN_13,
    authors = listOf("Ann Lee"),
    language = "en",
    publishedDate = "2008-08-01",
)

private fun google(
    reference: String = "vol1",
    title: String? = "The Great Experiment",
    authors: List<String> = listOf("Ann Lee"),
    isbn: String? = ISBN_13,
    description: String? = "A publisher description.",
    cover: String? = "https://books.example.com/cover.jpg",
    language: String? = "en",
    publishedDate: String? = "2008",
) = BookCandidate(EvidenceSource.GOOGLE_BOOKS, reference, title, authors, isbn, description, cover, language, publishedDate)

private class Lookup(private val result: LookupResult) : BookMetadataLookup {
    var asked: LookupQuery? = null
    override suspend fun invoke(query: LookupQuery): LookupResult {
        asked = query
        return result
    }
}

private fun lookupOf(vararg candidates: BookCandidate, warnings: List<String> = emptyList()) =
    Lookup(LookupResult(candidates.toList(), warnings))

private class Model(private val answer: FillerResponse = FillerResponse.Suggestion()) : MissingFieldsFiller {
    var asked: Set<MissingField>? = null
    var sawBook: BookToFix? = null
    override suspend fun invoke(book: BookToFix, missing: Set<MissingField>): FillerResponse {
        asked = missing
        sawBook = book
        return answer
    }
}

private suspend fun propose(book: BookToFix, lookup: BookMetadataLookup, model: MissingFieldsFiller): BookFixResponse =
    proposeBookFix(book = book, lookup = lookup, fill = model)

class BookFixEvidenceTest : BehaviorSpec({

    Given("a book with a valid ISBN that is missing its description and cover") {
        val book = storedBook.copy(description = null, cover = null)

        When("a catalog record with the same ISBN has both") {
            val lookup = lookupOf(google())
            val model = Model()
            val response = propose(book, lookup, model)

            Then("both come from the catalog, with their source, and the model is not called") {
                model.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.description shouldBe "A publisher description."
                    it.proposal.book.cover shouldBe "https://books.example.com/cover.jpg"
                    it.proposal.filled[MissingField.DESCRIPTION]?.origin shouldBe FieldOrigin.LOOKUP
                    it.proposal.filled[MissingField.DESCRIPTION]?.source shouldBe "Google Books (vol1)"
                    it.proposal.filled[MissingField.COVER]?.origin shouldBe FieldOrigin.LOOKUP
                    it.proposal.stillMissing shouldBe emptySet()
                }
            }

            Then("the lookup was given the valid ISBN, the title and the first author") {
                lookup.asked shouldBe LookupQuery("OL1W", ISBN_13, "The Great Experiment", "Ann Lee")
            }
        }

        When("the catalog record names the same book by its ISBN-10") {
            val response = propose(book, lookupOf(google(isbn = ISBN_10_OF_SAME_BOOK)), Model())

            Then("it is recognized as the same edition") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.book.cover shouldBe "https://books.example.com/cover.jpg" }
            }
        }

        When("the catalog only has the cover") {
            val model = Model(FillerResponse.Suggestion(description = "Model text"))
            val response = propose(book, lookupOf(google(description = null)), model)

            Then("the model is asked for the description only, and the two origins are kept apart") {
                model.asked shouldBe setOf(MissingField.DESCRIPTION)
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.filled[MissingField.COVER]?.origin shouldBe FieldOrigin.LOOKUP
                    it.proposal.filled[MissingField.DESCRIPTION]?.origin shouldBe FieldOrigin.AI
                    it.proposal.filled[MissingField.DESCRIPTION]?.source shouldBe null
                }
            }
        }

        When("the catalog record is a different book") {
            val model = Model(FillerResponse.Suggestion(description = "Model text"))
            propose(book, lookupOf(google(isbn = OTHER_ISBN, title = "Another Book", authors = listOf("Bo Kim"))), model)

            Then("it is ignored; the model is asked for the description only, because no model may supply a cover") {
                model.asked shouldBe setOf(MissingField.DESCRIPTION)
            }
        }

        When("the catalog record is in another language") {
            val model = Model()
            propose(book, lookupOf(google(language = "fr")), model)

            Then("it is ignored: its description would be in the wrong language") {
                model.asked shouldBe setOf(MissingField.DESCRIPTION)
            }
        }

        listOf(
            "This Is A New Release Of The Original 1920 Edition",
            "This work has been selected by scholars as being culturally important, and is part of the knowledge base of civilization.",
        ).forEach { boilerplate ->
            When("the catalog description is reprint boilerplate: '${boilerplate.take(40)}...'") {
                val model = Model()
                propose(book, lookupOf(google(description = boilerplate)), model)

                Then("it is not copied and the model is asked instead") {
                    model.asked shouldBe setOf(MissingField.DESCRIPTION)
                }
            }
        }

        When("the catalog cover is not an http(s) URL") {
            val response = propose(book, lookupOf(google(cover = "javascript:alert(1)", description = null)), Model())

            Then("it is never proposed") {
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> { it.stillMissing shouldBe setOf(MissingField.DESCRIPTION, MissingField.COVER) }
            }
        }

        When("the same fields come from two catalogs") {
            val ours = BookCandidate(EvidenceSource.CATALOG, "book-9", "The Great Experiment", listOf("Ann Lee"), ISBN_13, "Our description", null)
            val response = propose(book, lookupOf(google(), ours), Model())

            Then("the earlier source wins") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.description shouldBe "Our description"
                    it.proposal.book.cover shouldBe "https://books.example.com/cover.jpg"
                }
            }
        }
    }

    Given("a book without ISBN, with a title, an author and a publication year") {
        val book = storedBook.copy(isbn = null)

        When("a candidate matches the title and the first author, in the same year") {
            val response = propose(book, lookupOf(google()), Model())

            Then("the edition-specific ISBN is copied, and says it was matched by title and author") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.isbn shouldBe ISBN_13
                    it.proposal.filled[MissingField.ISBN]?.source shouldBe "Google Books (vol1), matched by title and author"
                }
            }
        }

        When("a candidate matches the title and author but was published in another year") {
            val model = Model()
            propose(book, lookupOf(google(publishedDate = "1999")), model)

            Then("the ISBN is not copied (it belongs to another edition) and the model is asked") {
                model.asked shouldBe setOf(MissingField.ISBN)
            }
        }

        When("two matching candidates disagree on the ISBN") {
            val model = Model()
            propose(book, lookupOf(google("a", isbn = ISBN_13), google("b", isbn = OTHER_ISBN)), model)

            Then("none is copied") {
                model.asked shouldBe setOf(MissingField.ISBN)
            }
        }

        When("the author is written surname first and has the same initial") {
            val response = propose(book, lookupOf(google(authors = listOf("Lee, Ann"))), Model())

            Then("it still matches") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.book.isbn shouldBe ISBN_13 }
            }
        }

        When("a candidate has the same title but a different author") {
            val model = Model()
            propose(book, lookupOf(google(authors = listOf("Zed Brown"))), model)

            Then("it is not accepted") {
                model.asked shouldBe setOf(MissingField.ISBN)
            }
        }

        When("a candidate has the same title and author surname but another first initial") {
            val model = Model()
            propose(book, lookupOf(google(authors = listOf("Bea Lee"))), model)

            Then("it is not accepted") {
                model.asked shouldBe setOf(MissingField.ISBN)
            }
        }

        When("a candidate title only starts with the stored title and is long enough") {
            val response = propose(book, lookupOf(google(title = "The Great Experiment: A Study")), Model())

            Then("it matches") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.book.isbn shouldBe ISBN_13 }
            }
        }
    }

    Given("a book that has no authors") {
        val book = storedBook.copy(isbn = null, authors = emptyList())

        When("a candidate has the same title") {
            val model = Model()
            propose(book, lookupOf(google()), model)

            Then("a title alone is never enough: nothing is copied") {
                model.asked shouldBe setOf(MissingField.ISBN, MissingField.AUTHORS)
            }
        }
    }

    Given("a book collected from Open Library that is missing its ISBN") {
        val book = storedBook.copy(isbn = null)

        When("Open Library finds an edition through the book's own work id") {
            val edition = BookCandidate(
                EvidenceSource.OPEN_LIBRARY, "OL1W", isbn = ISBN_13, publishedDate = "2003", matchedBySourceId = true,
            )
            val response = propose(book, lookupOf(edition), Model())

            Then("the ISBN is copied and the edition year is shown to the reviewer") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.isbn shouldBe ISBN_13
                    it.proposal.filled[MissingField.ISBN]?.source shouldBe "Open Library (OL1W), edition published 2003"
                }
            }
        }

        When("the edition's ISBN is invalid") {
            val model = Model()
            propose(book, lookupOf(BookCandidate(EvidenceSource.OPEN_LIBRARY, "OL1W", isbn = "9780306406158", matchedBySourceId = true)), model)

            Then("it is dropped and the model is asked") {
                model.asked shouldBe setOf(MissingField.ISBN)
            }
        }
    }

    Given("a book missing its title but with a valid ISBN") {
        val book = storedBook.copy(title = null)

        When("a catalog record has that ISBN") {
            val response = propose(book, lookupOf(google()), Model())

            Then("the title comes from the record") {
                response.shouldBeInstanceOf<BookFixResponse.Success> { it.proposal.book.title shouldBe "The Great Experiment" }
            }
        }
    }

    Given("a lookup that is partly unavailable") {
        val book = storedBook.copy(description = null)

        When("it reports a warning and the model can still answer") {
            val response = propose(
                book,
                lookupOf(warnings = listOf("Google Books is unavailable.")),
                Model(FillerResponse.Suggestion(description = "Model text")),
            )

            Then("the proposal comes from the model and carries the warning") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.filled[MissingField.DESCRIPTION]?.origin shouldBe FieldOrigin.AI
                    it.proposal.warnings shouldBe listOf("Google Books is unavailable.")
                }
            }
        }
    }

    Given("the model fails after the catalog found something") {
        val book = storedBook.copy(description = null, authors = emptyList())

        When("the catalog supplied the authors only") {
            val response = propose(
                book,
                lookupOf(google(description = null)),
                Model(FillerResponse.Failure(EXTERNAL_FAILURE_CODE, "provider down")),
            )

            Then("the catalog values are kept and the failure becomes a warning") {
                response.shouldBeInstanceOf<BookFixResponse.Success> {
                    it.proposal.book.authors shouldBe listOf("Ann Lee")
                    it.proposal.stillMissing shouldBe setOf(MissingField.DESCRIPTION)
                    it.proposal.warnings.single() shouldContain "provider down"
                }
            }
        }
    }

    Given("the model is asked after a catalog hit") {
        val book = storedBook.copy(title = null, description = null)

        When("the catalog supplied the title") {
            val model = Model(FillerResponse.Suggestion(description = "Model text"))
            propose(book, lookupOf(google(description = null)), model)

            Then("the model sees the title that was found") {
                model.sawBook?.title shouldBe "The Great Experiment"
            }
        }
    }

    Given("a Project Gutenberg book without authors") {
        val book = storedBook.copy(authors = emptyList(), detailUrl = "https://www.gutenberg.org/ebooks/1342", isbn = ISBN_13)

        When("a catalog record has authors for the same ISBN") {
            val lookup = lookupOf(google(authors = listOf("Ann Lee")))
            val response = propose(book, lookup, Model())

            Then("they are not proposed either: a missing author is often correct there") {
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> {
                    it.warnings.single() shouldContain "anonymous"
                }
            }
        }
    }

    Given("a book whose only gap is the cover and no catalog has one") {
        When("a proposal is requested") {
            val model = Model()
            val response = propose(storedBook.copy(cover = null), lookupOf(google(cover = null)), model)

            Then("the model is not called and the reviewer is told why the cover is missing") {
                model.asked shouldBe null
                response.shouldBeInstanceOf<BookFixResponse.NoProposal> {
                    it.warnings.single() shouldContain "Cover not found"
                }
            }
        }
    }

    Given("stored languages in the forms found in the data") {
        val book = storedBook.copy(description = null)

        listOf("ger" to "de", "English" to "en", "und" to "en", "mul" to "fr", null to "en", "fre" to "fr", "eng" to "en-US").forEach { (stored, candidate) ->
            When("the book says '$stored' and the catalog says '$candidate'") {
                val model = Model()
                propose(book.copy(language = stored), lookupOf(google(language = candidate)), model)

                Then("the record is accepted: it is the same language, or one side cannot be told") {
                    model.asked shouldBe null
                }
            }
        }

        listOf("fre" to "en", "ger" to "fr", "jpn" to "en").forEach { (stored, candidate) ->
            When("the book says '$stored' and the catalog says '$candidate'") {
                val model = Model()
                propose(book.copy(language = stored), lookupOf(google(language = candidate)), model)

                Then("the record is rejected and the model is asked instead") {
                    model.asked shouldBe setOf(MissingField.DESCRIPTION)
                }
            }
        }
    }

    Given("the language normalization") {
        Then("639-2, names and tagged forms map to the 639-1 code, and what cannot be told is null") {
            "ger".toLanguageCodeOrNull() shouldBe "de"
            "dut".toLanguageCodeOrNull() shouldBe "nl"
            "Chinese".toLanguageCodeOrNull() shouldBe "zh"
            "pt-BR".toLanguageCodeOrNull() shouldBe "pt"
            "xx".toLanguageCodeOrNull() shouldBe "xx"
            "und".toLanguageCodeOrNull() shouldBe null
            "mul".toLanguageCodeOrNull() shouldBe null
            "".toLanguageCodeOrNull() shouldBe null
            null.toLanguageCodeOrNull() shouldBe null
        }
    }
})
