package org.opira.common.utils

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class CryptoUtilsTest : BehaviorSpec({
    Given("CryptoUtils constantTimeEquals and sha256Hex") {
        When("comparing identical strings") {
            Then("it should return true") {
                constantTimeEquals("secret-token-12345", "secret-token-12345") shouldBe true
                constantTimeEquals("", "") shouldBe true
            }
        }

        When("comparing different strings") {
            Then("it should return false") {
                constantTimeEquals("secret-token-12345", "secret-token-12346") shouldBe false
                constantTimeEquals("secret", "secrets") shouldBe false
                constantTimeEquals("abc", "def") shouldBe false
            }
        }

        When("comparing with nulls") {
            Then("it should return false") {
                constantTimeEquals(null, "secret") shouldBe false
                constantTimeEquals("secret", null) shouldBe false
                constantTimeEquals(null, null) shouldBe false
            }
        }

        When("computing sha256Hex") {
            Then("it should return consistent sha256 hex string") {
                val hash1 = sha256Hex("hello-world")
                val hash2 = sha256Hex("hello-world")
                hash1 shouldBe hash2
                hash1.length shouldBe 64
            }
        }
    }
})
