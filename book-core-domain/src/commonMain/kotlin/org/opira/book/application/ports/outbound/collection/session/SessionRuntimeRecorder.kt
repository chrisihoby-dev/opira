package org.opira.book.application.ports.outbound.collection.session

/**
 * Outbound port recording the build identity of the worker that took ownership of a session. Called after a worker
 * acquires the session's lease (start, resume and recovery), so a resumed session records the build that runs it now.
 */
fun interface SessionRuntimeRecorder {
    suspend operator fun invoke(sessionId: String)
}
