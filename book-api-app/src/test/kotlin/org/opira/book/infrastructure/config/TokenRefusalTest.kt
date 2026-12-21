package org.opira.book.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.bookapi.infrastructure.config.refuses
import org.opira.common.utils.sha256Hex
import org.opira.user.application.ports.outbound.auth.TokenRevocationChecker

private const val RAW_TOKEN = "header.payload.signature"

class TokenRefusalTest : BehaviorSpec({

    Given("a token checked against the revocation list") {
        When("the list says it is revoked") {
            Then("the token is refused") {
                TokenRevocationChecker { true }.refuses(RAW_TOKEN) shouldBe true
            }
        }

        When("the list says it is not revoked") {
            Then("the token is accepted") {
                TokenRevocationChecker { false }.refuses(RAW_TOKEN) shouldBe false
            }
        }

        When("the list cannot tell") {
            Then("the token is refused, so an outage never re-opens a logged-out session") {
                TokenRevocationChecker { null }.refuses(RAW_TOKEN) shouldBe true
            }
        }

        When("the list is asked") {
            Then("it receives the token's hash, never the token itself") {
                val asked = mutableListOf<String>()
                TokenRevocationChecker { hash -> asked += hash; false }.refuses(RAW_TOKEN)
                asked shouldBe listOf(sha256Hex(RAW_TOKEN))
            }
        }
    }
})
