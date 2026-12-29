package org.opira.scrapapi.scraper.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.scrapapi.scraper.application.ports.outbound.auth.RawTokenRevocationChecker

private const val RAW_TOKEN = "header.payload.signature"

class TokenRefusalTest : BehaviorSpec({

    Given("a token checked against the auth server") {
        When("the auth server refuses it") {
            Then("the token is refused") {
                RawTokenRevocationChecker { true }.refuses(RAW_TOKEN) shouldBe true
            }
        }

        When("the auth server still holds its session") {
            Then("the token is accepted") {
                RawTokenRevocationChecker { false }.refuses(RAW_TOKEN) shouldBe false
            }
        }

        When("the auth server cannot tell") {
            Then("the token is refused, so an outage never re-opens a logged-out session") {
                RawTokenRevocationChecker { null }.refuses(RAW_TOKEN) shouldBe true
            }
        }
    }
})
