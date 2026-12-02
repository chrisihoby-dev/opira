package org.opira.scrapapi.scraper.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class UrlSitesTest : BehaviorSpec({
    Given("an address of a known site") {
        listOf(
            "https://covers.openlibrary.org/b/id/1-M.jpg?default=false" to "openlibrary.org",
            "https://OPENLIBRARY.org/a" to "openlibrary.org",
            "https://www.gutenberg.org/ebooks/8310" to "gutenberg.org",
            "  https://gutenberg.org/ebooks/8310  " to "gutenberg.org",
        ).forEach { (address, site) ->
            When("the address is $address") {
                Then("its site is $site, whatever the sub-domain or the case") {
                    siteOf(address) shouldBe site
                }
            }
        }
    }

    Given("an address that only looks like a known site") {
        When("the site name is in the path or is the start of another host") {
            Then("it is another site") {
                siteOf("https://evil.example/gutenberg.org") shouldBe "evil.example"
                siteOf("https://gutenberg.org.evil.example/x") shouldBe "evil.example"
            }
        }
    }

    Given("an address with no usable site") {
        listOf(
            "http://127.0.0.1:8080/internal",
            "http://169.254.169.254/latest",
            "http://localhost/x",
            "not a url",
            "",
        ).forEach { address ->
            When("the address is '$address'") {
                Then("it has no site") {
                    siteOf(address) shouldBe null
                }
            }
        }
    }
})
