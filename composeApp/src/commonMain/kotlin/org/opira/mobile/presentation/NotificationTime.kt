package org.opira.mobile.presentation

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * How long before [now] this moment was, `5 minutes ago`. A moment that is still to come is "Just now": the clocks of the
 * server and of the phone are never exactly the same.
 */
fun Instant.agoFrom(now: Instant): String {
    val elapsed = now - this
    return when {
        elapsed < 1.minutes -> "Just now"
        elapsed < 1.hours -> ago(elapsed.inWholeMinutes, "minute")
        elapsed < 1.days -> ago(elapsed.inWholeHours, "hour")
        else -> ago(elapsed.inWholeDays, "day")
    }
}

private fun ago(count: Long, unit: String): String = if (count == 1L) "1 $unit ago" else "$count ${unit}s ago"
