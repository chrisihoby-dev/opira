package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

private const val PATH = "/storage/v1/object/public/images/profiles/b8165281-235c-429b-83e1-e6d6a0def411"
private const val STACK = "http://10.0.2.2:4200"

class PictureAddressTest : BehaviorSpec({

    Given("a picture uploaded to the stack's storage") {
        When("the web app uploaded it, with the address of the browser") {
            Then("it is loaded from the address the phone uses") {
                pictureAddress("http://127.0.0.1:4200$PATH.png?t=1798653457038", STACK) shouldBe
                    "$STACK$PATH.png?t=1798653457038"
                pictureAddress(" http://localhost:4200$PATH.webp ", "$STACK/") shouldBe "$STACK$PATH.webp"
            }
        }

        When("the phone uploaded it") {
            Then("its address does not change") {
                pictureAddress("$STACK$PATH.jpg?v=1798653457038", STACK) shouldBe "$STACK$PATH.jpg?v=1798653457038"
            }
        }

        When("the stack address is missing or not an http(s) address") {
            Then("the saved address is tried") {
                listOf("", "10.0.2.2:4200", "javascript:alert(1)").forEach { stackUrl ->
                    pictureAddress("https://opira.example$PATH.png", stackUrl) shouldBe "https://opira.example$PATH.png"
                }
            }
        }
    }

    Given("a picture kept elsewhere") {
        Then("it is loaded as it is") {
            listOf(
                "https://lh3.googleusercontent.com/a/some-picture=s96-c",
                "https://pictures.example$PATH.svg", // not a kind of picture the apps upload
                "https://pictures.example$PATH.png?download=1",
                "https://pictures.example/a?next=http://127.0.0.1$PATH.png",
            ).forEach { link -> pictureAddress(link, STACK) shouldBe link }
        }
    }

    Given("no picture, or something that is not an http(s) link") {
        Then("nothing is loaded, so the initial shows") {
            listOf(null, "", "   ", "javascript:alert(1)", "data:image/png;base64,iVBORw0KGgo=", "$PATH.png")
                .forEach { picture -> pictureAddress(picture, STACK).shouldBeNull() }
        }
    }
})
