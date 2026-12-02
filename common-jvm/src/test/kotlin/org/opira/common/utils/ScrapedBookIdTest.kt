package org.opira.common.utils

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.UUID

class ScrapedBookIdTest : BehaviorSpec({
    val page = "https://books.example/p/books/maybe-a-note-would-help/123"

    Given("the same page reached with a different address spelling") {
        listOf(
            "tracking parameters" to "$page?aid=42&utm_source=mail",
            "a fragment" to "$page#reviews",
            "a trailing slash" to "$page/",
            "an upper-case host" to "https://BOOKS.example/p/books/maybe-a-note-would-help/123",
            "another scheme" to "http://books.example/p/books/maybe-a-note-would-help/123",
            "an explicit port" to "https://books.example:443/p/books/maybe-a-note-would-help/123",
            "surrounding spaces" to "  $page  ",
        ).forEach { (spelling, variant) ->
            When("the address has $spelling") {
                Then("the id is the one of the plain address") {
                    scrapedBookId(variant) shouldBe scrapedBookId(page)
                }
            }
        }
    }

    Given("two different pages") {
        When("their paths differ") {
            Then("their ids differ") {
                scrapedBookId("https://books.example/p/books/a/1") shouldNotBe scrapedBookId("https://books.example/p/books/a/2")
            }
        }

        When("only the case of the path differs") {
            Then("their ids differ, because paths are case-sensitive") {
                scrapedBookId("https://books.example/p/Books/a") shouldNotBe scrapedBookId("https://books.example/p/books/a")
            }
        }

        When("they have the same path on two sites") {
            Then("their ids differ") {
                scrapedBookId("https://www.gutenberg.org/ebooks/1342") shouldNotBe
                    scrapedBookId("https://books.example/ebooks/1342")
            }
        }
    }

    Given("a page id") {
        When("it is computed twice") {
            Then("it is the same, and it is the string form of a UUID") {
                val id = scrapedBookId(page)

                id shouldBe scrapedBookId(page)
                UUID.fromString(id).toString() shouldBe id
            }
        }

        When("it is computed for a known address") {
            Then("it never changes between releases") {
                // Stored ids must stay valid: changing the normalization or the hashing would split every page again.
                scrapedBookId("https://www.gutenberg.org/ebooks/1342") shouldBe
                    UUID.nameUUIDFromBytes("www.gutenberg.org/ebooks/1342".toByteArray()).toString()
            }
        }
    }

    Given("an address that is not a valid URI") {
        When("the id is computed") {
            Then("it still gives a stable id, ignoring query and fragment") {
                scrapedBookId("not a url?x=1#y") shouldBe scrapedBookId("not a url?x=2")
            }
        }
    }
})
