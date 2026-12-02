package org.opira.book.application.usecase.utils

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder

private val logger = Logger.withTag("RuntimeRecording")

/**
 * Records where the worker runs on the session. It is bookkeeping: a failure is logged and never fails the session,
 * while cancellation is always propagated.
 */
suspend fun recordRuntimeSafely(sessionId: String, recorder: SessionRuntimeRecorder) {
    runCatching { recorder(sessionId) }.onFailure { cause ->
        if (cause is CancellationException) throw cause
        logger.w(cause) { "Could not record where session $sessionId runs; continuing without it." }
    }
}
