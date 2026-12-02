package org.opira.scrapapi.scraper.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

private fun environmentOf(vararg entries: Pair<String, String>): (String) -> String? = entries.toMap()::get

class ScraperRuntimeIdentityTest : BehaviorSpec({

    Given("the build arguments baked into a container image") {
        When("the commit is known and the tree was clean") {
            val build = resolveBuildIdentity(environmentOf("BUILD_GIT_SHA" to "edbe066a", "BUILD_GIT_DIRTY" to "false"))

            Then("the build is the commit alone") {
                build shouldBe "edbe066a"
            }
        }

        When("the commit is known and uncommitted changes were deployed") {
            val build = resolveBuildIdentity(environmentOf("BUILD_GIT_SHA" to "edbe066a", "BUILD_GIT_DIRTY" to "true"))

            Then("the build says so, so a dirty image is never mistaken for the commit") {
                build shouldBe "edbe066a (dirty)"
            }
        }

        When("the dirty flag is missing") {
            val build = resolveBuildIdentity(environmentOf("BUILD_GIT_SHA" to "edbe066a"))

            Then("the build is the commit alone") {
                build shouldBe "edbe066a"
            }
        }
    }

    Given("a run without a usable build identity") {
        When("nothing is set, the commit is blank, or the image was built without provenance") {
            Then("the build is unknown rather than a misleading placeholder") {
                resolveBuildIdentity(environmentOf()) shouldBe null
                resolveBuildIdentity(environmentOf("BUILD_GIT_SHA" to "  ")) shouldBe null
                resolveBuildIdentity(environmentOf("BUILD_GIT_SHA" to "unknown", "BUILD_GIT_DIRTY" to "true")) shouldBe null
            }
        }
    }
})
