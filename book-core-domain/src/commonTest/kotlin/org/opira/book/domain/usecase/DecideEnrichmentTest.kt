package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.usecase.errorFixer.decideEnrichment
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.EnrichmentSkipReason
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.QuotaLimit
import org.opira.book.domain.model.book.model.toEnrichmentDecision

private const val ISBN = "9780306406157"
private const val FOUND_DESCRIPTION = "A description found in a catalog."
private const val FOUND_COVER = "https://covers.example/book.png"
private const val RETRY_SECONDS = 60L
private const val EXTERNAL_CODE = "502"

private val storedBook = BookToFix(
    id = "record-1",
    title = "A Title",
    isbn = ISBN,
    authors = listOf("An Author"),
)

private fun lookupReturning(candidate: BookCandidate?, warnings: List<String> = emptyList()) =
    BookMetadataLookup { LookupResult(listOfNotNull(candidate), warnings) }

private fun catalogRecord(description: String? = null, cover: String? = null) = BookCandidate(
    source = EvidenceSource.CATALOG,
    reference = "catalog-1",
    isbn = ISBN,
    description = description,
    cover = cover,
)

class DecideEnrichmentTest : BehaviorSpec({

    Given("a record that lacks a description and a cover, and a catalog record with the same ISBN that has both") {
        val lookup = lookupReturning(catalogRecord(FOUND_DESCRIPTION, FOUND_COVER))

        When("the enrichment is decided") {
            val decision = decideEnrichment(lookup = lookup, book = storedBook)

            Then("the record is complete, and every value comes from the catalog, never from a model") {
                decision.shouldBeInstanceOf<EnrichmentDecision.Complete> {
                    it.book.description shouldBe FOUND_DESCRIPTION
                    it.book.cover shouldBe FOUND_COVER
                    it.filled.keys shouldBe setOf(MissingField.DESCRIPTION, MissingField.COVER)
                    it.filled.values.all { provenance -> provenance.origin == FieldOrigin.LOOKUP } shouldBe true
                }
            }
        }
    }

    Given("the same record, and a catalog record that has a description but no cover") {
        val lookup = lookupReturning(catalogRecord(description = FOUND_DESCRIPTION))

        When("the enrichment is decided") {
            val decision = decideEnrichment(lookup = lookup, book = storedBook)

            Then("the description is kept and the record stays incomplete, with the cover still missing") {
                decision.shouldBeInstanceOf<EnrichmentDecision.Partial> {
                    it.filled.keys shouldBe setOf(MissingField.DESCRIPTION)
                    it.stillMissing shouldBe setOf(MissingField.COVER)
                }
            }
        }
    }

    Given("a catalog that knows nothing about the book") {
        val lookup = lookupReturning(null)

        When("the enrichment is decided") {
            val decision = decideEnrichment(lookup = lookup, book = storedBook)

            Then("nothing is taken, and no value is invented") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NO_MATCH)
            }
        }
    }

    Given("a catalog record about another book (a different ISBN)") {
        val other = catalogRecord(FOUND_DESCRIPTION, FOUND_COVER).copy(isbn = "9780134757599")
        val lookup = lookupReturning(other)

        When("the enrichment is decided") {
            val decision = decideEnrichment(lookup = lookup, book = storedBook)

            Then("the same acceptance rules as the single-record fixer refuse it") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NO_MATCH)
            }
        }
    }

    Given("a source that was unavailable and offered nothing") {
        val lookup = lookupReturning(null, warnings = listOf("Open Library is unavailable; this proposal does not use it."))

        When("the enrichment is decided") {
            val decision = decideEnrichment(lookup = lookup, book = storedBook)

            Then("the record is left for a later run, and the report says the source was the reason") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
            }
        }
    }

    Given("a record that has nothing missing, or nothing to search with") {
        val lookup = lookupReturning(catalogRecord(FOUND_DESCRIPTION, FOUND_COVER))
        val complete = storedBook.copy(description = "D", cover = FOUND_COVER)
        val nothingToSearch = BookToFix(id = "record-2")

        When("the enrichment is decided") {
            val noWork = decideEnrichment(lookup = lookup, book = complete)
            val noKey = decideEnrichment(lookup = lookup, book = nothingToSearch)

            Then("it is skipped with the matching reason") {
                noWork shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NOTHING_MISSING)
                noKey shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.INSUFFICIENT_DATA)
            }
        }
    }

    Given("the other outcomes a fix proposal can have") {
        val book = FixedBook(id = "record-1")

        When("they are mapped to decisions") {
            Then("a proposal with nothing missing is complete, and one with something missing is partial") {
                BookFixResponse.Success(FixProposal(book, emptyMap(), emptySet())).toEnrichmentDecision()
                    .shouldBeInstanceOf<EnrichmentDecision.Complete>()
                BookFixResponse.Success(FixProposal(book, emptyMap(), setOf(MissingField.COVER))).toEnrichmentDecision()
                    .shouldBeInstanceOf<EnrichmentDecision.Partial>()
            }

            Then("a failed source or a quota answer leaves the record for later") {
                val unavailable = EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
                BookFixResponse.ExternalFailure(EXTERNAL_CODE, "down").toEnrichmentDecision() shouldBe unavailable
                BookFixResponse.QuotaExceeded(QuotaLimit.GLOBAL_PER_DAY, RETRY_SECONDS).toEnrichmentDecision() shouldBe unavailable
            }

            Then("a degraded proposal that found nothing is a source problem, a complete one that found nothing is a miss") {
                val degraded = BookFixResponse.NoProposal(NoProposalReason.NO_USABLE_SUGGESTION, emptySet(), degraded = true)
                val clean = BookFixResponse.NoProposal(NoProposalReason.NOT_FIXABLE, emptySet())
                degraded.toEnrichmentDecision() shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
                clean.toEnrichmentDecision() shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NO_MATCH)
            }
        }
    }
})
