package org.opira.mobile.components

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class OwnEditsTest : BehaviorSpec({

    Given("someone who types faster than the values come back") {
        val edits = OwnEdits()
        listOf("a", "ab", "abc").forEach(edits::send)

        When("an older edit comes back") {
            val isOwn = edits.takeBack("ab")

            Then("it is known as the field's own, so it does not erase the newest character") {
                isOwn shouldBe true
                edits.areOnTheirWay shouldBe true
            }
        }

        When("the last one comes back") {
            val isOwn = edits.takeBack("abc")

            Then("nothing is on its way any more, the skipped ones included") {
                isOwn shouldBe true
                edits.areOnTheirWay shouldBe false
            }
        }
    }

    Given("a value the ViewModel sets itself, such as the reset of the form") {
        val edits = OwnEdits()
        listOf("a", "ab").forEach(edits::send)

        Then("it is not taken for an edit, and what was on its way no longer counts") {
            edits.takeBack("") shouldBe false
            edits.areOnTheirWay shouldBe false
            edits.takeBack("ab") shouldBe false
        }
    }

    Given("a field nobody typed in") {
        Then("no value is its own") {
            OwnEdits().takeBack("") shouldBe false
        }
    }
})
