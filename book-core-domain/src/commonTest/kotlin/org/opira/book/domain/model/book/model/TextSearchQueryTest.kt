package org.opira.book.domain.model.book.model

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class TextSearchQueryTest : BehaviorSpec({
    Given("a search of several words") {
        When("every word is a real word") {
            Then("every one is required") {
                textSearchQueryOf("stephen king") shouldBe """"stephen" "king""""
                textSearchQueryOf("king stephen") shouldBe """"king" "stephen""""
                textSearchQueryOf("python programming") shouldBe """"python" "programming""""
            }
        }

        When("it holds common English words") {
            Then("they are not required, so a book without them is still found") {
                textSearchQueryOf("love and war") shouldBe """"love" "war""""
                textSearchQueryOf("history of rome") shouldBe """"history" "rome""""
                textSearchQueryOf("the lord of the rings") shouldBe """"lord" "rings""""
                textSearchQueryOf("dinosaurs for kids") shouldBe """"dinosaurs" "kids""""
            }

            Then("capitals do not matter for that, and the typed word keeps its case") {
                textSearchQueryOf("  Love   AND  War ") shouldBe """"Love" "War""""
            }
        }

        When("it holds only common words") {
            Then("they stay required, so the search still works") {
                textSearchQueryOf("the") shouldBe """"the""""
                textSearchQueryOf("the and of") shouldBe """"the" "and" "of""""
            }
        }

        When("a word is a title that looks common") {
            Then("`it` is not treated as a common word") {
                textSearchQueryOf("stephen king it") shouldBe """"stephen" "king" "it""""
            }
        }

        When("a word has punctuation inside") {
            Then("it stays one required term") {
                textSearchQueryOf("spider-man") shouldBe """"spider-man""""
                textSearchQueryOf("o'brien") shouldBe """"o'brien""""
            }
        }
    }

    Given("a phrase in quotes") {
        When("it is typed alone or with other words") {
            Then("it stays a phrase, with its own common words") {
                textSearchQueryOf(""""war and peace"""") shouldBe """"war and peace""""
                textSearchQueryOf(""""war and peace" tolstoy""") shouldBe """"tolstoy" "war and peace""""
            }

            Then("common words next to a phrase are not required") {
                textSearchQueryOf(""""big cats" and the""") shouldBe """"big cats""""
            }
        }

        When("the closing quote is missing") {
            Then("the phrase runs to the end") {
                textSearchQueryOf("""king "stephen king""") shouldBe """"king" "stephen king""""
            }
        }
    }

    Given("a word that starts with a dash") {
        When("it follows a word") {
            Then("it excludes the books that have it") {
                textSearchQueryOf("king -stephen") shouldBe """"king" -stephen"""
                textSearchQueryOf("king -quiz -guide") shouldBe """"king" -quiz -guide"""
            }
        }

        When("it is alone") {
            Then("it is kept as it is") {
                textSearchQueryOf("-stephen") shouldBe "-stephen"
            }
        }
    }

    Given("text that could break the query") {
        When("it holds only punctuation") {
            Then("nothing is searched") {
                listOf("", "   ", "&", "-", "--", """"""", """""""", """" """", "\\", "...", "\"\\\"").forEach {
                    textSearchQueryOf(it) shouldBe ""
                }
            }
        }

        When("a quote or a backslash is typed inside a word or a phrase") {
            Then("the result has balanced quotes and no backslash, whatever was typed") {
                listOf(
                    """love" -war "x""",
                    """a\" b""",
                    """"foo\" bar""",
                    """king"stephen""",
                    "\\\\\\ \"\\\" x",
                    """"" "" """"",
                    "tab\tseparated\nlines",
                ).forEach { typed ->
                    val result = textSearchQueryOf(typed)
                    (result.count { it == '"' } % 2) shouldBe 0
                    result.contains('\\') shouldBe false
                }
            }

            Then("the words around the stray quote are still found") {
                textSearchQueryOf("""king"stephen""") shouldBe """"king" "stephen""""
            }

            Then("an exclusion that a backslash splits stays one exclusion") {
                textSearchQueryOf("""king -foo\bar""") shouldBe """"king" -"foo bar""""
            }
        }
    }
})
