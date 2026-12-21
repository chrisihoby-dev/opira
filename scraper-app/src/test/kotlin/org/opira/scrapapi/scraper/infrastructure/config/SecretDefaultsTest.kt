package org.opira.scrapapi.scraper.infrastructure.config

import com.typesafe.config.ConfigFactory
import com.typesafe.config.ConfigParseOptions
import com.typesafe.config.ConfigResolveOptions
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class SecretDefaultsTest : BehaviorSpec({

    Given("the scraper's application.conf, read as if no environment variable were set") {
        val config = ConfigFactory
            .parseResources("application.conf", ConfigParseOptions.defaults().setAllowMissing(false))
            .resolve(ConfigResolveOptions.defaults().setUseSystemEnvironment(false))

        Then("it has no token signing secret, so the scraper refuses to start rather than trust a value anyone can read") {
            config.hasPath("supabase.auth.signingSecret") shouldBe false
        }
    }
})
