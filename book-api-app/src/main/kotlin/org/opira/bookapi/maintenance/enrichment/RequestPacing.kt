package org.opira.bookapi.maintenance.enrichment

import java.util.concurrent.atomic.AtomicReference
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.bookapi.application.adapters.outbound.lookup.LookupHttpException

private const val HTTP_TOO_MANY_REQUESTS = 429

/** Lets at most one request through per [minInterval], however many callers ask. */
internal class RequestPacer(
    private val minInterval: Duration,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    private val mutex = Mutex()
    private var lastPermit: ComparableTimeMark? = null

    suspend fun await() = mutex.withLock {
        lastPermit?.let { last ->
            val wait = minInterval - last.elapsedNow()
            if (wait.isPositive()) delay(wait)
        }
        lastPermit = timeSource.markNow()
    }
}

/** Remembers that a source answered "too many requests", so the job can wait once and then stop. */
internal class RateLimitBreaker {
    private val tripped = AtomicReference<String?>(null)

    fun trip(source: String) {
        tripped.set(source)
    }

    /** The source that was rate limited since the last call, if any; the memory is cleared. */
    fun takeTrip(): String? = tripped.getAndSet(null)
}

/**
 * [delegate], reporting a "too many requests" answer to [breaker] under [name]. The answer is rethrown, so the
 * composite lookup turns it into a warning as before.
 */
internal fun BookMetadataLookup.watchedBy(name: String, breaker: RateLimitBreaker): BookMetadataLookup =
    BookMetadataLookup { query ->
        try {
            this(query)
        } catch (e: LookupHttpException) {
            if (e.status == HTTP_TOO_MANY_REQUESTS) breaker.trip(name)
            throw e
        }
    }

/** [this] model filler, reporting a "too many requests" failure to [breaker] under [name]. The failure is returned as it is. */
internal fun MissingFieldsFiller.watchedBy(name: String, breaker: RateLimitBreaker): MissingFieldsFiller =
    MissingFieldsFiller { book, missing ->
        val answer = this(book, missing)
        if (answer is FillerResponse.Failure && answer.failureCode == HTTP_TOO_MANY_REQUESTS) breaker.trip(name)
        answer
    }
