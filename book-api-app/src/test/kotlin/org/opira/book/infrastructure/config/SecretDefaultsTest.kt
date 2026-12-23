package org.opira.book.infrastructure.config

import com.typesafe.config.ConfigFactory
import com.typesafe.config.ConfigParseOptions
import com.typesafe.config.ConfigResolveOptions
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class SecretDefaultsTest : BehaviorSpec({

    Given("the book API's application.conf, read as if no environment variable were set") {
        val config = ConfigFactory
            .parseResources("application.conf", ConfigParseOptions.defaults().setAllowMissing(false))
            .resolve(ConfigResolveOptions.defaults().setUseSystemEnvironment(false))

        Then("it has no token signing secret, so the API refuses to start rather than trust a value anyone can read") {
            config.hasPath("supabase.auth.signingSecret") shouldBe false
        }

        Then("it has no webhook secret, for the same reason") {
            config.hasPath("supabase.webhookSecret") shouldBe false
        }

        Then("it has no admin bootstrap password, so an email alone skips the bootstrap") {
            config.hasPath("admin.bootstrap.password") shouldBe false
        }

        Then("it leaves new accounts unconfirmed, so forgetting the setting never opens an account nobody proved is theirs") {
            config.getBoolean("supabase.auth.autoConfirmEmail") shouldBe false
        }
    }
})
