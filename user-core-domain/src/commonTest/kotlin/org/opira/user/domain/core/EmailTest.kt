package org.opira.user.domain.core

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeSingleton
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class EmailTest : BehaviorSpec({

    Given("the same address typed in several ways") {
        val typed = listOf("reader.new@example.com", "Reader.New@Example.com", "READER.NEW@EXAMPLE.COM", " reader.new@example.com ")

        When("each one is read as an email") {
            val emails = typed.map(Email::of)

            Then("they are one and the same, in lower case and without the spaces") {
                emails.toSet().shouldBeSingleton { it?.value shouldBe "reader.new@example.com" }
            }
        }
    }

    Given("no address") {
        listOf(null, "", "   ").forEach { text ->
            When("'$text' is read as an email") {
                Then("there is none") { Email.of(text).shouldBeNull() }
            }
        }
    }

    Given("an address the sign-up form refuses") {
        When("a provider such as Google gives it") {
            Then("it is an email all the same: the form is checked where someone types it") {
                isValidEmail("o'brien@example.com") shouldBe false
                Email.of("o'brien@example.com")?.value shouldBe "o'brien@example.com"
            }
        }
    }

    Given("the address of a local installation, without a dot") {
        When("someone types it") {
            Then("it is accepted") { isValidEmail("admin@localhost") shouldBe true }
        }
    }

    Given("a message that names an email") {
        When("it is written") {
            Then("it shows the address alone, without the name of the type") {
                "User with email ${email("Reader@Example.com")} exists" shouldBe "User with email reader@example.com exists"
            }
        }
    }
})
