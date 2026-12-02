package org.opira.mobile

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private const val EXPECTED_SUM = 3
private const val FIRST_OPERAND = 1
private const val SECOND_OPERAND = 2

class ComposeAppCommonTest : BehaviorSpec({
    Given("Two numbers") {
        When("Adding 1 and 2") {
            Then("The sum should equal 3") {
                (FIRST_OPERAND + SECOND_OPERAND) shouldBe EXPECTED_SUM
            }
        }
    }
})
