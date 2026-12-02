package org.opira.book.application.usecase.utils

import co.touchlab.kermit.Logger
import kotlin.time.Clock.System.now
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.TimeZone.Companion.currentSystemDefault
import kotlinx.datetime.toLocalDateTime

private val logger = Logger.withTag("ScrapingCompletion")

private const val DURATION_SECOND_UNIT = 1000.0
private const val DECIMAL_PRECISION = 100
private const val FRACTIONAL_DIGITS = 2

fun logCompletion(startInstant: Instant, url: String, cause: Throwable?) {
    val endInstant = now()
    val duration: Duration = endInstant - startInstant
    val timeZone = currentSystemDefault()
    val startDateTime = startInstant.toLocalDateTime(timeZone)
    val endDateTime = endInstant.toLocalDateTime(timeZone)
    val durationSeconds = duration.inWholeMilliseconds / DURATION_SECOND_UNIT

    cause?.let {
        logger.e(it) {
            "Scraping failed during flow collection. start: $startDateTime, end: $endDateTime, duration: ${
                formatDuration(
                    durationSeconds
                )
            } s"
        }
    } ?: run {
        logger.i {
            "Scraping of books from root url: $url finished. start: $startDateTime, end: $endDateTime, duration: ${
                formatDuration(
                    durationSeconds
                )
            } s"
        }
    }
}

private fun formatDuration(seconds: Double): String {
    val rounded = (seconds * DECIMAL_PRECISION).toLong() / DECIMAL_PRECISION.toDouble()
    val whole = rounded.toLong()
    val frac = ((rounded - whole) * DECIMAL_PRECISION).toInt()
    return "$whole.${frac.toString().padStart(FRACTIONAL_DIGITS, '0')}"
}
