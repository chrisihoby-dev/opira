package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.usecase.errorFixer.checkAiDescription
import org.opira.book.domain.model.book.model.AiDescriptionRejection
import org.opira.book.domain.model.book.model.AiDescriptionVerdict
import org.opira.book.domain.model.book.model.BookToFix

private const val GOOD =
    "A history of how a small river town grew into a regional power over two centuries, told through its merchants and its rulers."
private const val OVER_LONG_REPEATS = 12

private val book = BookToFix(
    id = "record-1",
    title = "The Rise of the Empire",
    authors = listOf("Ann Lee"),
    language = "en",
)

/** The reasons the rules give for [text], or an empty set when it is accepted. */
private fun reasonsFor(text: String, of: BookToFix = book): Set<AiDescriptionRejection> =
    when (val verdict = of.checkAiDescription(text)) {
        is AiDescriptionVerdict.Accepted -> emptySet()
        is AiDescriptionVerdict.Rejected -> verdict.reasons
    }

class AiDescriptionRulesTest : BehaviorSpec({

    Given("a plain, specific description of the right length") {
        When("it is checked") {
            val verdict = book.checkAiDescription("  $GOOD  ")

            Then("it is accepted, trimmed") {
                verdict.shouldBeInstanceOf<AiDescriptionVerdict.Accepted> { it.text shouldBe GOOD }
            }
        }
    }

    Given("answers that break one rule each") {
        Then("a note shorter than a sentence is too short") {
            reasonsFor("A short note.") shouldContain AiDescriptionRejection.TOO_SHORT
        }

        Then("a text over 1,000 characters is too long") {
            reasonsFor(GOOD.repeat(OVER_LONG_REPEATS)) shouldBe setOf(AiDescriptionRejection.TOO_LONG)
        }

        Then("markup, markdown, a link or an email address make it more than plain text") {
            listOf("$GOOD <b>Bold</b>", "$GOOD **really**", "$GOOD [more](x)", "$GOOD See https://example.com now", "$GOOD Write to a@b.org")
                .forEach { reasonsFor(it) shouldBe setOf(AiDescriptionRejection.MARKUP_OR_URL) }
        }

        Then("hedging means the model is guessing") {
            listOf("likely", "probably", "appears to", "seems", "may be").forEach { hedge ->
                reasonsFor("$GOOD It is $hedge a classic.") shouldBe setOf(AiDescriptionRejection.HEDGED)
            }
        }

        Then("first person or \"as an AI\" is the model talking to us") {
            listOf("I'm not sure, but", "As an AI I know", "I believe it is").forEach { talk ->
                reasonsFor("$GOOD $talk it matters.") shouldContain AiDescriptionRejection.FIRST_PERSON
            }
        }

        Then("the title said again is no description") {
            reasonsFor("The Rise of the Empire.") shouldContain AiDescriptionRejection.REPEATS_TITLE
            reasonsFor("The rise of the empire (a book by Ann Lee).") shouldContain AiDescriptionRejection.REPEATS_TITLE
        }

        Then("a year that is not in the title or the authors looks invented") {
            reasonsFor("$GOOD It was published in 1987.") shouldBe setOf(AiDescriptionRejection.UNEXPLAINED_NUMBER)
        }
    }

    Given("numbers that the title explains") {
        val numbered = book.copy(title = "Fahrenheit 451")

        Then("a number from the title is fine") {
            reasonsFor("$GOOD The number 451 is the temperature at which paper burns.", numbered) shouldBe emptySet()
        }
    }

    Given("a book recorded in French") {
        val french = book.copy(language = "fr")
        val englishAnswer = "The story of a family that moved to the city and was changed by the work of the people around them."
        val frenchAnswer = "Le roman suit une famille qui quitte la campagne pour la ville et se trouve transformée par ceux qu'elle y rencontre."

        Then("an English answer is refused, a French one is accepted") {
            reasonsFor(englishAnswer, french) shouldBe setOf(AiDescriptionRejection.WRONG_LANGUAGE)
            reasonsFor(frenchAnswer, french) shouldBe emptySet()
        }

        Then("the same English answer is fine when the record is English or its language is unknown") {
            reasonsFor(englishAnswer, book) shouldBe emptySet()
            reasonsFor(englishAnswer, book.copy(language = null)) shouldBe emptySet()
            reasonsFor(englishAnswer, book.copy(language = "und")) shouldBe emptySet()
        }
    }

    Given("an answer that breaks several rules") {
        Then("every broken rule is reported, so the report can count them") {
            reasonsFor("I think it is probably 1987.") shouldBe setOf(
                AiDescriptionRejection.TOO_SHORT,
                AiDescriptionRejection.HEDGED,
                AiDescriptionRejection.FIRST_PERSON,
                AiDescriptionRejection.UNEXPLAINED_NUMBER,
            )
        }
    }
})
