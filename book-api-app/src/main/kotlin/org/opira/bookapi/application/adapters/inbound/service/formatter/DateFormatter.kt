package org.opira.bookapi.application.adapters.inbound.service.formatter


import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant


/**
 * Formats an [Instant] into a human-readable date-time string including the provided [timeZone].
 *
 * Output format example: `2025-03-17 18:52:50.159537 (Europe/Paris)`.
 */
@OptIn(ExperimentalTime::class)
fun Instant.toDateTimeString(timeZone: TimeZone): String {
    val localDateTime = this.toLocalDateTime(timeZone)
    return "${localDateTime.date} ${localDateTime.time} (${timeZone.id})"
}
