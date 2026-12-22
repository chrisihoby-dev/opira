package org.opira.book.application.ports.outbound.collection.session

import kotlin.time.Instant
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus

/**
 * Outbound port for creating a new persistent collection session.
 */
fun interface CollectionSessionCreator {
    suspend fun createSession(target: CollectionTarget): CollectionSession
}

/**
 * Outbound port for fetching a single collection session by its ID.
 */
fun interface CollectionSessionProvider {
    suspend fun getSession(sessionId: String): CollectionSession?
}

/**
 * Outbound port for updating collection session lifecycle status.
 */
fun interface CollectionSessionStatusUpdater {
    suspend fun updateSessionStatus(sessionId: String, status: CollectionSessionStatus, pauseReason: String?)

    suspend fun updateSessionStatus(sessionId: String, status: CollectionSessionStatus) {
        updateSessionStatus(sessionId, status, null)
    }
}

/**
 * Outbound port for atomic Compare-And-Set status transitions. Leaving PAUSED also clears the reason of that pause.
 */
fun interface CollectionSessionStatusCasUpdater {
    suspend fun compareAndSetStatus(
        sessionId: String,
        expected: CollectionSessionStatus,
        newStatus: CollectionSessionStatus
    ): Boolean
}

/**
 * Outbound port for an atomic pause: the session becomes PAUSED with [pauseReason] only if its status is one of
 * [expectedAnyOf], in a single step, so a status set by someone else in the meantime (failed, completed, already paused)
 * is never overwritten. A null [pauseReason] records a pause without a reason (an admin's own pause).
 *
 * @return `true` if the session was paused, `false` if it was gone or no longer in one of [expectedAnyOf].
 */
fun interface CollectionSessionPauseCasUpdater {
    suspend fun compareAndPause(
        sessionId: String,
        expectedAnyOf: Set<CollectionSessionStatus>,
        pauseReason: String?
    ): Boolean
}

/**
 * Outbound port for atomically incrementing numerical metrics of a session.
 */
fun interface CollectionSessionCountsUpdater {
    suspend fun incrementSessionCountsRaw(
        sessionId: String,
        harvestedDelta: Int,
        scrapedDelta: Int,
        successDelta: Int,
        failureDelta: Int,
        externalErrorsDelta: Int
    )

    suspend fun incrementSessionCounts(
        sessionId: String,
        harvestedDelta: Int = 0,
        scrapedDelta: Int = 0,
        successDelta: Int = 0,
        failureDelta: Int = 0,
        externalErrorsDelta: Int = 0
    ) {
        incrementSessionCountsRaw(
            sessionId = sessionId,
            harvestedDelta = harvestedDelta,
            scrapedDelta = scrapedDelta,
            successDelta = successDelta,
            failureDelta = failureDelta,
            externalErrorsDelta = externalErrorsDelta
        )
    }
}

/**
 * Outbound port for recording session completion timestamp.
 */
fun interface CollectionSessionEndUpdater {
    suspend fun updateSessionEnd(sessionId: String, endedAt: Instant)
}

/**
 * Outbound port for querying paginated collection sessions.
 */
fun interface CollectionSessionsProvider {
    suspend fun getSessions(query: CollectionSessionQuery): CollectionSessionPagedResult
}

/**
 * Outbound port for updating session runtime configuration (concurrency, delay).
 */
fun interface CollectionSessionConfigUpdater {
    suspend fun updateSessionConfig(sessionId: String, concurrency: Int?, delayMs: Long?)
}

/**
 * Outbound port for updating session catalog harvesting status.
 */
fun interface CollectionSessionHarvestingStatusUpdater {
    suspend fun markHarvestingComplete(sessionId: String, harvestError: String?)

    suspend fun markHarvestingComplete(sessionId: String) {
        markHarvestingComplete(sessionId, null)
    }
}

/**
 * Aggregated repository port managing persistence and querying of collection sessions.
 */
interface CollectionSessionRepository :
    CollectionSessionCreator,
    CollectionSessionProvider,
    CollectionSessionsProvider,
    CollectionSessionStatusUpdater,
    CollectionSessionStatusCasUpdater,
    CollectionSessionPauseCasUpdater,
    CollectionSessionHarvestingStatusUpdater,
    CollectionSessionCountsUpdater,
    CollectionSessionEndUpdater,
    CollectionSessionConfigUpdater
