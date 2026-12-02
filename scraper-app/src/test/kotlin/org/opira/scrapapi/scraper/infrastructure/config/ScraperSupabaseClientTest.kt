package org.opira.scrapapi.scraper.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private const val KEY = "a-service-role-key"

class ScraperSupabaseClientTest : BehaviorSpec({

    Given("the scraper pointed at a hosted Supabase project") {
        When("its configuration is a bare host") {
            val client = createScraperSupabaseClient("abcdefgh.supabase.co", KEY)

            Then("it reaches the project over HTTPS, as before") {
                client.supabaseHttpUrl shouldBe "https://abcdefgh.supabase.co"
            }
        }
    }

    Given("the scraper pointed at the self-hosted stack inside Docker") {
        When("its configuration is a URL with its scheme") {
            val client = createScraperSupabaseClient("http://gateway:8000", KEY)

            Then("it reaches the gateway over plain HTTP, not through a forced https://") {
                client.supabaseHttpUrl shouldBe "http://gateway:8000"
            }
        }
    }
})
