package org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry

import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.Tracer
import io.opentelemetry.extension.kotlin.asContextElement
import kotlinx.coroutines.withContext

/**
 * Functional utility to wrap a suspend block inside an OpenTelemetry Span.
 * Safely propagates the span into the coroutine context using [asContextElement].
 */
@Suppress("TooGenericExceptionCaught")
suspend inline fun <T> Tracer.withSpan(
    spanName: String,
    crossinline block: suspend () -> T
): T {
    val span = this.spanBuilder(spanName).startSpan()
    return try {
        withContext(span.asContextElement()) {
            block()
        }
    } catch (e: Exception) {
        span.recordException(e)
        span.setStatus(StatusCode.ERROR)
        throw e
    } finally {
        span.end()
    }
}
