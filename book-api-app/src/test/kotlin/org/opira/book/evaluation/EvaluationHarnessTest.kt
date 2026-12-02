package org.opira.book.evaluation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.missingFields

private val truth = GoldenTruth(
    title = "The Great Experiment",
    isbn = "9780306406157",
    authors = listOf("Ann Lee"),
)

/**
 * Guards the evaluation harness itself, which is run by hand: the golden set must stay loadable and honest, and the
 * grading must tell a correct value from a different one. (The evaluation is not part of the gate; these tests are.)
 */
class EvaluationHarnessTest : BehaviorSpec({

    Given("the golden set shipped with the tests") {
        val entries = loadGoldenSet().entries

        Then("it holds masked books with a known truth and real failures without one") {
            entries.count { it.set == "masked" } shouldBe 20
            entries.count { it.set == "real" } shouldBe 40
            entries.filter { it.set == "masked" }.all { it.truth != null } shouldBe true
            entries.filter { it.set == "real" }.all { it.truth == null } shouldBe true
        }

        Then("every masked book is missing exactly the fields its scenario names, and has its truth") {
            entries.filter { it.set == "masked" }.forEach { entry ->
                val expected = entry.scenario.split('+').map { it.uppercase() }.toSet()
                val missing = entry.stored.toBookToFix().missingFields().map { it.name }.toSet()
                missing shouldBe expected
                entry.truth!!.isbn.length shouldBe 13
            }
        }

        Then("every real failure has something to identify it") {
            entries.filter { it.set == "real" }.forEach { it.stored.id.length shouldBeGreaterThan 0 }
            entries.map { it.stored.id }.distinct().size shouldBe entries.size
        }
    }

    Given("a proposed book graded against the truth") {
        val book = FixedBook(id = "1", title = "The Great Experiment", authors = listOf("Lee, Ann"), isbn = "0306406152")

        Then("the same edition in another ISBN form is correct") {
            judge(MissingField.ISBN, book, truth) shouldBe Verdict.CORRECT
        }

        Then("another ISBN is reported as different, not as a verdict of a wrong book") {
            judge(MissingField.ISBN, book.copy(isbn = "9780306406164"), truth) shouldBe Verdict.DIFFERENT
            judge(MissingField.ISBN, book.copy(isbn = null), truth) shouldBe Verdict.DIFFERENT
        }

        Then("the title and the first author are compared the way a person would") {
            judge(MissingField.TITLE, book.copy(title = "the great experiment!"), truth) shouldBe Verdict.CORRECT
            judge(MissingField.TITLE, book.copy(title = "Another Book"), truth) shouldBe Verdict.DIFFERENT
            judge(MissingField.AUTHORS, book, truth) shouldBe Verdict.CORRECT
            judge(MissingField.AUTHORS, book.copy(authors = listOf("Zed Brown")), truth) shouldBe Verdict.DIFFERENT
        }

        Then("descriptions and covers have no automatic truth, and without a truth nothing is graded") {
            judge(MissingField.DESCRIPTION, book, truth) shouldBe Verdict.UNCHECKED
            judge(MissingField.COVER, book, truth) shouldBe Verdict.UNCHECKED
            judge(MissingField.ISBN, book, null) shouldBe Verdict.UNCHECKED
        }
    }
})
