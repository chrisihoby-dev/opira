package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

class IsbnTest : BehaviorSpec({
    Given("an ISBN-13 that starts with 978") {
        When("converted to ISBN-10") {
            Then("the prefix is dropped and the check digit is recomputed") {
                "9780306406157".toIsbn10OrNull() shouldBe "0306406152"
                "9780198526636".toIsbn10OrNull() shouldBe "0198526636"
            }
        }

        When("the ISBN-10 check digit is X") {
            Then("it is written as an upper-case X") {
                "978-3-16-148410-0".toIsbn10OrNull() shouldBe "316148410X"
            }
        }
    }

    Given("an ISBN that has no ISBN-10 form") {
        When("it is an ISBN-13 starting with 979") {
            Then("there is none") {
                "9791032305690".toIsbn10OrNull() shouldBe null
            }
        }

        When("it is not a valid ISBN") {
            Then("there is none") {
                "9780306406158".toIsbn10OrNull() shouldBe null
                "1342".toIsbn10OrNull() shouldBe null
            }
        }
    }

    Given("an ISBN-10") {
        When("converted to ISBN-10") {
            Then("it is returned in its canonical form") {
                "0-306-40615-2".toIsbn10OrNull() shouldBe "0306406152"
            }
        }
    }

    Given("the spellings of an ISBN") {
        When("it is an ISBN-10 with hyphens") {
            Then("they are the text as given, the canonical form and the ISBN-13 form") {
                "0-306-40615-2".isbnSpellings() shouldBe setOf("0-306-40615-2", "0306406152", "9780306406157")
            }
        }

        When("it is an ISBN-13") {
            Then("they include its ISBN-10 form, so a book stored under the ISBN-10 is found") {
                "9780306406157".isbnSpellings() shouldBe setOf("9780306406157", "0306406152")
            }
        }

        When("it is an ISBN-13 starting with 979") {
            Then("only the ISBN-13 itself") {
                "9791032305690".isbnSpellings() shouldBe setOf("9791032305690")
            }
        }

        When("it is not an ISBN at all (a Gutenberg ebook number)") {
            Then("only the text as given") {
                "1342".isbnSpellings() shouldBe setOf("1342")
            }
        }

        When("it is blank or missing") {
            Then("there is none") {
                "  ".isbnSpellings().shouldBeEmpty()
                (null as String?).isbnSpellings().shouldBeEmpty()
            }
        }
    }
})
