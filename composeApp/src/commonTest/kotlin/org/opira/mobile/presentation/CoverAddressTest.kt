package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private const val HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
private const val STORED = "/storage/v1/object/public/images/books-cover/$HASH.png"
private const val STACK = "http://10.0.2.2:8000"

class CoverAddressTest : BehaviorSpec({

    Given("a cover stored on the stack's own storage") {
        When("the app knows its stack address") {
            Then("the cover is loaded from that address") {
                coverAddress(STORED, STACK) shouldBe "$STACK$STORED"
            }

            Then("a trailing slash on the address does not double the slash") {
                coverAddress(STORED, "$STACK/") shouldBe "$STACK$STORED"
            }

            Then("spaces around the stored path are ignored") {
                coverAddress("  $STORED ", STACK) shouldBe "$STACK$STORED"
            }
        }

        When("the stack address is missing or not an http(s) address") {
            Then("no cover is loaded, so the placeholder shows") {
                coverAddress(STORED, "").shouldBeNull()
                coverAddress(STORED, "10.0.2.2:8000").shouldBeNull()
                coverAddress(STORED, "javascript:alert(1)").shouldBeNull()
            }
        }
    }

    Given("a cover that is an http(s) link") {
        Then("it is loaded as it is, whatever the stack address") {
            coverAddress("https://covers.openlibrary.org/b/id/1-L.jpg", STACK) shouldBe
                "https://covers.openlibrary.org/b/id/1-L.jpg"
            coverAddress("http://books.google.com/c.jpg", "") shouldBe "http://books.google.com/c.jpg"
        }
    }

    Given("a cover that is neither") {
        Then("nothing is loaded") {
            listOf(
                null,
                "",
                "   ",
                "data:image/png;base64,iVBORw0KGgo=",
                "javascript:alert(1)",
                "/images/cover.png", // another path of the stack
                "/storage/v1/object/public/images/../$HASH.png", // a path the domain never stores
                "/storage/v1/object/sign/images/books-cover/$HASH.png", // a signed object, not a public one
            ).forEach { cover -> coverAddress(cover, STACK).shouldBeNull() }
        }
    }

    Given("a copied cover and the source's own link") {
        val link = "https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg"

        Then("the copy is tried first, then the link") {
            coverAddresses(STORED, link, STACK) shouldBe listOf("$STACK$STORED", link)
        }

        Then("when the copy cannot be addressed, the link is the only address") {
            coverAddresses(STORED, link, "") shouldBe listOf(link)
        }

        Then("a cover that is the link itself is tried once") {
            coverAddresses(link, link, STACK) shouldBe listOf(link)
        }

        Then("an original that is not an http(s) link is never loaded, not even a stored path") {
            listOf("javascript:alert(1)", "data:image/png;base64,iVBORw0KGgo=", STORED, "  ", null).forEach { original ->
                coverAddresses(STORED, original, STACK) shouldBe listOf("$STACK$STORED")
            }
        }

        Then("with no cover and no original there is nothing to load") {
            coverAddresses(null, null, STACK) shouldBe emptyList()
        }
    }
})
