package org.opira.book.adapters.auth

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.opira.book.email
import org.opira.bookapi.application.adapters.auth.authAccountOf

private fun account(app: String?, user: String? = null, confirmed: Boolean = true, mailed: Boolean = false) = authAccountOf(
    userId = "user-1",
    email = email("alex@mail.example"),
    emailConfirmed = confirmed,
    confirmationMailed = mailed,
    appMetadata = app?.let { Json.parseToJsonElement(it).jsonObject },
    userMetadata = user?.let { Json.parseToJsonElement(it).jsonObject },
)

private const val GOOGLE = """{"provider":"google","providers":["google"]}"""
private const val EMAIL_ONLY = """{"provider":"email","providers":["email"]}"""

class AuthAccountMapperTest : BehaviorSpec({
    Given("what the auth server says about how a user signs in") {
        mapOf(
            GOOGLE to true,
            """{"provider":"email","providers":["email","google"]}""" to true,
            """{"provider":"google"}""" to true,
            EMAIL_ONLY to false,
            """{"provider":"email","providers":[]}""" to false,
            """{"provider":"email"}""" to false,
        ).forEach { (metadata, fromProvider) ->
            When("it is $metadata") {
                Then("the user comes from a provider: $fromProvider") {
                    account(metadata).fromProvider shouldBe fromProvider
                }
            }
        }
    }

    Given("a confirmed email") {
        When("the user comes from a provider") {
            Then("the provider vouches for it") { account(GOOGLE).emailVerified shouldBe true }
        }
        When("the user typed it, and followed the link mailed to it") {
            Then("it is theirs") { account(EMAIL_ONLY, mailed = true).emailVerified shouldBe true }
        }
        When("the user typed it, and nothing was mailed") {
            Then("nobody checked it") { account(EMAIL_ONLY).emailVerified shouldBe false }
        }
    }

    Given("an email that is not confirmed") {
        listOf(GOOGLE, EMAIL_ONLY).forEach { metadata ->
            When("the account is $metadata") {
                Then("it is not verified") { account(metadata, confirmed = false, mailed = true).emailVerified shouldBe false }
            }
        }
    }

    Given("the name, the picture and the roles of a user") {
        When("the provider gives them all") {
            (val firstName, val lastName, val picture, val roles) = account(
                app = """{"provider":"google","roles":["user","admin"]}""",
                user = """{"full_name":"  Alex  van Doe ","avatar_url":"https://example.com/a.png"}""",
            )

            Then("the first word is the first name, and the rest the last name") {
                firstName shouldBe "Alex"
                lastName shouldBe "van Doe"
                picture shouldBe "https://example.com/a.png"
                roles shouldBe listOf("user", "admin")
            }
        }

        When("the provider gives none, or empty ones") {
            (val firstName, val lastName, val picture, val roles) = account(app = GOOGLE, user = """{"full_name":null,"avatar_url":null}""")

            Then("nothing is made up") {
                firstName.isNullOrBlank() shouldBe true
                lastName shouldBe null
                picture shouldBe null
                roles shouldBe null
            }
        }
    }
})
