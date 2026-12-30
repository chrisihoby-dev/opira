package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class NotificationTimeTest : BehaviorSpec({
    val now = Instant.parse("2026-12-30T12:00:00Z")

    Given("a notification of some time ago") {
        listOf(
            0.seconds to "Just now",
            59.seconds to "Just now",
            1.minutes to "1 minute ago",
            2.minutes - 1.seconds to "1 minute ago",
            59.minutes to "59 minutes ago",
            1.hours to "1 hour ago",
            23.hours to "23 hours ago",
            1.days to "1 day ago",
            2.days - 1.seconds to "1 day ago",
            40.days to "40 days ago",
        ).forEach { (elapsed, text) ->
            Then("$elapsed after it, it says: $text") {
                (now - elapsed).agoFrom(now) shouldBe text
            }
        }
    }

    Given("a notification dated by a server whose clock is ahead of the phone") {
        Then("it says that it has just come, never a time below zero") {
            (now + 3.minutes).agoFrom(now) shouldBe "Just now"
        }
    }
})
