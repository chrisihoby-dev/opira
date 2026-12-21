package org.opira.common.ktor

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.string.shouldContain
import io.ktor.server.config.ApplicationConfigurationException
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import org.opira.common.utils.createTestConfig

/** Starts an app that checks tokens with [settings], and returns why it refused to start. */
private fun startupFailure(settings: MapApplicationConfig): ApplicationConfigurationException =
    shouldThrow<ApplicationConfigurationException> {
        testApplication {
            environment { config = settings }
            application { configureAuth() }
            startApplication()
        }
    }

class SigningSecretRequiredTest : BehaviorSpec({

    Given("an app started without SUPABASE_SIGNING_SECRET") {
        val settings = MapApplicationConfig(
            "supabase.domain" to "test.supabase.co",
            "supabase.auth.standardApiAudience" to "authenticated",
        )

        Then("it refuses to start and names the variable to set") {
            startupFailure(settings).message shouldContain "SUPABASE_SIGNING_SECRET"
        }
    }

    Given("an app started with a blank SUPABASE_SIGNING_SECRET") {
        val settings = createTestConfig(serviceRole = "service-role", signingSecret = " ")

        Then("it refuses to start too, rather than check tokens against a blank key") {
            startupFailure(settings).message shouldContain "SUPABASE_SIGNING_SECRET"
        }
    }
})
