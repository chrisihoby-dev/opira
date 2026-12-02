package org.opira.scrapapi.scraper.adapters.outbound.shared

import arrow.resilience.Schedule
import arrow.resilience.retry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException

private const val RETRIES = 3L

class RetrySchedulesTest : BehaviorSpec({

    Given("a retry schedule that stops on cancellation") {
        val schedule = Schedule.recurs<Throwable>(RETRIES).stopOnCancellation()

        When("the action is cancelled, as when its session is paused") {
            var calls = 0
            val thrown = shouldThrow<CancellationException> {
                schedule.retry {
                    calls++
                    throw CancellationException("Session paused via database state")
                }
            }

            Then("the cancellation goes through at once, without a retry") {
                calls shouldBe 1
                thrown.message shouldBe "Session paused via database state"
            }
        }

        When("the action fails in an ordinary way") {
            var calls = 0
            shouldThrow<IllegalStateException> {
                schedule.retry {
                    calls++
                    error("Gutendex returned 503")
                }
            }

            Then("it is retried as before") {
                calls shouldBe RETRIES.toInt() + 1
            }
        }
    }
})
