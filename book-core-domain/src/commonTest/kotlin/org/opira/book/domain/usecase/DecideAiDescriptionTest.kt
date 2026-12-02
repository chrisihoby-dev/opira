package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.application.usecase.errorFixer.decideAiDescription
import org.opira.book.domain.model.book.model.AiDescriptionRejection
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.EnrichmentSkipReason
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.MissingField

private const val ISBN = "9780306406157"
private const val ANSWER =
    "A history of how a small river town grew into a regional power over two centuries, told through its merchants and its rulers."
private const val FAILURE_CODE = 429
private const val LONG_TITLE_LENGTH = 300

/** A book that lacks only its description. */
private val descriptionOnly = BookToFix(
    id = "record-1",
    title = "The Rise of the Empire",
    cover = "https://covers.example/rise.png",
    isbn = ISBN,
    authors = listOf("Ann Lee"),
)

/** A filler that records what it was asked and answers with [answer]. */
private class DescriptionRecordingFiller(private val answer: FillerResponse) : MissingFieldsFiller {
    var asked: Set<MissingField>? = null
    var calls = 0
    override suspend fun invoke(book: BookToFix, missing: Set<MissingField>): FillerResponse {
        asked = missing
        calls++
        return answer
    }
}

private suspend fun decide(book: BookToFix, filler: MissingFieldsFiller) = decideAiDescription(fill = filler, book = book)

class DecideAiDescriptionTest : BehaviorSpec({

    Given("a book that lacks only its description, and a model that answers with a good text") {
        val filler = DescriptionRecordingFiller(FillerResponse.Suggestion(description = ANSWER))

        When("the AI stage decides") {
            val decision = decide(descriptionOnly, filler)

            Then("the model is asked for the description and nothing else") {
                filler.asked shouldBe setOf(MissingField.DESCRIPTION)
            }

            Then("the record is complete, the text is flagged as written by a model, and nothing else changed") {
                decision.shouldBeInstanceOf<EnrichmentDecision.Complete> {
                    it.book.description shouldBe ANSWER
                    it.book.title shouldBe descriptionOnly.title
                    it.book.isbn shouldBe ISBN
                    it.book.authors shouldBe descriptionOnly.authors
                    it.book.cover shouldBe descriptionOnly.cover
                    it.filled.keys shouldBe setOf(MissingField.DESCRIPTION)
                    it.filled.getValue(MissingField.DESCRIPTION).origin shouldBe FieldOrigin.AI
                }
            }
        }
    }

    Given("a model that also returns a title, authors and an ISBN nobody asked for") {
        val filler = DescriptionRecordingFiller(
            FillerResponse.Suggestion(description = ANSWER, title = "Another Title", isbn = "9780134757599", authors = listOf("Someone Else")),
        )

        When("the AI stage decides") {
            val decision = decide(descriptionOnly, filler)

            Then("only the description is read: a model never supplies a title, authors or an ISBN") {
                decision.shouldBeInstanceOf<EnrichmentDecision.Complete> {
                    it.book.title shouldBe descriptionOnly.title
                    it.book.authors shouldBe descriptionOnly.authors
                    it.book.isbn shouldBe ISBN
                }
            }
        }
    }

    Given("a model that does not know the book") {
        When("it answers nothing, or only blanks") {
            val none = decide(descriptionOnly, DescriptionRecordingFiller(FillerResponse.Suggestion()))
            val blank = decide(descriptionOnly, DescriptionRecordingFiller(FillerResponse.Suggestion(description = "   ")))

            Then("nothing is invented: the record is left, with the reason") {
                none shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.AI_NO_ANSWER)
                blank shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.AI_NO_ANSWER)
            }
        }
    }

    Given("a model that answers with a guess") {
        When("the text hedges and carries an invented year") {
            val decision = decide(descriptionOnly, DescriptionRecordingFiller(FillerResponse.Suggestion(description = "$ANSWER It is probably from 1987.")))

            Then("it is refused, and the report can say which rules refused it") {
                decision shouldBe EnrichmentDecision.Untouched(
                    EnrichmentSkipReason.AI_REJECTED,
                    setOf(AiDescriptionRejection.HEDGED, AiDescriptionRejection.UNEXPLAINED_NUMBER),
                )
            }
        }
    }

    Given("a model call that failed") {
        When("the AI stage decides") {
            val decision = decide(descriptionOnly, DescriptionRecordingFiller(FillerResponse.Failure(FAILURE_CODE, "rate limited")))

            Then("the record is left for a later run") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
            }
        }
    }

    Given("records the AI stage must not touch") {
        val filler = DescriptionRecordingFiller(FillerResponse.Suggestion(description = ANSWER))

        When("the record lacks more than the description") {
            val decision = decide(descriptionOnly.copy(cover = null), filler)

            Then("it is skipped without asking the model: a text there would not decide its publication") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NOT_DESCRIPTION_ONLY)
                filler.calls shouldBe 0
            }
        }

        When("the record has nothing missing") {
            val decision = decide(descriptionOnly.copy(description = "Already described."), filler)

            Then("it is skipped, and the model is not asked") {
                decision shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.NOTHING_MISSING)
                filler.calls shouldBe 0
            }
        }

        When("the title is page residue") {
            val overLong = decide(descriptionOnly.copy(title = "T".repeat(LONG_TITLE_LENGTH)), filler)
            val residue = decide(descriptionOnly.copy(title = "A Great Book Read more Show less"), filler)

            Then("the model is not asked: it would clean the page text instead of describing a book") {
                overLong shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.INSUFFICIENT_DATA)
                residue shouldBe EnrichmentDecision.Untouched(EnrichmentSkipReason.INSUFFICIENT_DATA)
                filler.calls shouldBe 0
            }
        }
    }
})
