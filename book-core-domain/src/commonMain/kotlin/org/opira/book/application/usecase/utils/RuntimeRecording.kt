package org.opira.book.application.usecase.utils

import arrow.core.raise.catch
import co.touchlab.kermit.Logger
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder

private val logger = Logger.withTag("RuntimeRecording")

/**
 * Records where the worker runs on the session. It is bookkeeping: a failure is logged and never fails the session,
 * while cancellation is always propagated.
 */
suspend fun recordRuntimeSafely(sessionId: String, recorder: SessionRuntimeRecorder) {
    catch({ recorder(sessionId) }) { cause ->
        logger.w(cause) { "Could not record where session $sessionId runs; continuing without it." }
    }
}
