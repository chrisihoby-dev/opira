package org.opira.common.utils

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private const val SECURE_COVER =
    "https://books.google.com/books/content?id=vol1&printsec=frontcover&img=1&zoom=1&source=gbs_api"

class GoogleCoverUrlTest : BehaviorSpec({

    Given("a cover link as Google Books gives it") {
        val asGiven = "http://books.google.com/books/content?id=vol1&printsec=frontcover&img=1&zoom=1&edge=curl&source=gbs_api"

        When("it is secured") {
            Then("it is https and has no page-curl effect") {
                secureGoogleCoverUrl(asGiven) shouldBe SECURE_COVER
            }
        }
    }

    Given("a cover link that is already secure") {
        When("it is secured again") {
            Then("it is unchanged") {
                secureGoogleCoverUrl(SECURE_COVER) shouldBe SECURE_COVER
            }
        }
    }

    Given("a cover link with surrounding spaces") {
        When("it is secured") {
            Then("the spaces are dropped") {
                secureGoogleCoverUrl("  $SECURE_COVER ") shouldBe SECURE_COVER
            }
        }
    }
})
