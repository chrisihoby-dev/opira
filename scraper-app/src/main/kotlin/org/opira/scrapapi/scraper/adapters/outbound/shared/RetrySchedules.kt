package org.opira.scrapapi.scraper.adapters.outbound.shared

import arrow.resilience.Schedule
import kotlinx.coroutines.CancellationException

/**
 * Ends a retry schedule as soon as the failure is a cancellation, so it propagates at once.
 *
 * Pausing a session cancels its running requests; retrying that cancellation would keep a paused session working and
 * swallow the signal (the project rule: never swallow `CancellationException`).
 */
fun <Output> Schedule<Throwable, Output>.stopOnCancellation(): Schedule<Throwable, Output> =
    doWhile { error, _ -> error !is CancellationException }
