package org.opira.scrapapi.scraper.adapters.outbound.gutendex

import arrow.resilience.Schedule
import arrow.resilience.ScheduleStep
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeLessThan
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private const val RETRIES = 5
private const val INITIAL_DELAY_MS = 100L
private val failure = IllegalStateException("Gutendex returned 503")

/** The delays a schedule gives for one failure after another, until it stops or [limit] delays are collected. */
private tailrec suspend fun <Output> delays(
    step: ScheduleStep<Throwable, Output>,
    limit: Int,
    collected: List<Duration> = emptyList(),
): List<Duration> =
    if (collected.size == limit) {
        collected
    } else {
        when (val decision = step(failure)) {
            is Schedule.Decision.Continue -> delays(decision.step, limit, collected + decision.delay)
            is Schedule.Decision.Done -> collected
        }
    }

class GutendexRetryScheduleTest : BehaviorSpec({

    Given("the Gutendex retry schedule, five retries from 100 ms") {
        val schedule = createDefaultGutendexRetrySchedule(
            maxAttempts = RETRIES.toLong(),
            initialDelayMs = INITIAL_DELAY_MS,
        )

        When("a request fails every time") {
            val jittered = delays(schedule.step, limit = RETRIES + 1)
            val plain = delays(Schedule.exponential<Throwable>(INITIAL_DELAY_MS.milliseconds).step, limit = RETRIES)

            Then("every retry waits less than the plain exponential delay, so each one is jittered, not only the first") {
                jittered shouldHaveSize RETRIES
                jittered.zip(plain).forEach { pair -> pair.first shouldBeLessThan pair.second }
            }
        }
    }
})
