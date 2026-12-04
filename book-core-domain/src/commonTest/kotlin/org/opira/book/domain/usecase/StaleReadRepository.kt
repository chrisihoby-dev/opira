package org.opira.book.domain.usecase

import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.FAILED

/** What someone else does to the session while an engine is running into trouble. */
internal enum class Meanwhile {
    /** Nobody touches the session. */
    NOTHING,

    /** The session fails before the engine checks it, so the engine sees FAILED. */
    FAILED,

    /**
     * The session fails right after the engine checks it: the engine's next read still sees the session running. Only
     * an atomic write keeps the failure.
     */
    FAILED_AFTER_THE_CHECK,
}

/**
 * A session store where [Meanwhile] can happen: a session can fail in plain view, or behind the engine's back, where
 * the next read of it still returns the session as it was before the failure.
 */
internal open class StaleReadRepository : FakeCollectionSessionRepository() {
    private val staleReads = mutableMapOf<String, CollectionSession>()

    /** Applies [meanwhile] to every session in the store. */
    suspend fun happen(meanwhile: Meanwhile) {
        sessions.keys.toList().forEach { sessionId ->
            when (meanwhile) {
                Meanwhile.NOTHING -> Unit
                Meanwhile.FAILED -> updateSessionStatus(sessionId, FAILED)
                Meanwhile.FAILED_AFTER_THE_CHECK -> {
                    val beforeTheFailure = getSession(sessionId) ?: return@forEach
                    updateSessionStatus(sessionId, FAILED)
                    staleReads[sessionId] = beforeTheFailure
                }
            }
        }
    }

    override suspend fun getSession(sessionId: String): CollectionSession? =
        staleReads.remove(sessionId) ?: super.getSession(sessionId)

    /** What the store really holds, for the test's own checks: never a stale copy. */
    fun stored(sessionId: String): CollectionSession = sessions.getValue(sessionId)
}
