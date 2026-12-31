package org.opira.book.infrastructure.config

import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.awaitCancellation
import org.opira.bookapi.infrastructure.config.configureProfileRepair
import org.opira.user.application.ports.inbound.auth.RepairProfilesUseCase

class ProfileRepairTest : BehaviorSpec({
    Given("the repair of the profiles, installed in the API") {
        When("the API starts") {
            Then("it repairs at once, without holding the start back, and stops with the API") {
                val started = AtomicInteger()
                val stopped = AtomicInteger()
                testApplication {
                    application {
                        dependencies.provide<RepairProfilesUseCase> {
                            RepairProfilesUseCase {
                                started.incrementAndGet()
                                try {
                                    awaitCancellation()
                                } finally {
                                    stopped.incrementAndGet()
                                }
                            }
                        }
                        configureProfileRepair()
                    }
                    startApplication()

                    eventually(5.seconds) { started.get() shouldBe 1 }
                    stopped.get() shouldBe 0
                }
                eventually(5.seconds) { stopped.get() shouldBe 1 }
            }
        }
    }
})
