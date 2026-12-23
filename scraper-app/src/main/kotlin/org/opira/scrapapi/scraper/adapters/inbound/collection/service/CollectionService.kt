package org.opira.scrapapi.scraper.adapters.inbound.collection.service

import arrow.core.raise.catch
import io.ktor.websocket.CloseReason
import io.ktor.websocket.CloseReason.Codes.INTERNAL_ERROR
import io.ktor.websocket.CloseReason.Codes.NORMAL
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.GetCollectedItemsUseCase
import org.opira.book.application.ports.inbound.collection.GetCollectionSessionUseCase
import org.opira.book.application.ports.inbound.collection.ListCollectionSessionsUseCase
import org.opira.book.application.ports.inbound.collection.PauseCollectionUseCase
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.inbound.collection.ResumeCollectionUseCase
import org.opira.book.application.ports.inbound.collection.StartCollectionUseCase
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.canPause
import org.opira.book.domain.model.book.scraped.canResume
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionSessionsPagedResponse
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.toPagedResponse
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.CollectionTargetCheck

private const val MONITOR_POLL_INTERVAL_MS = 1000L

private val TERMINAL_STATUSES = setOf(
    CollectionSessionStatus.COMPLETED,
    CollectionSessionStatus.PARTIALLY_COMPLETED,
    CollectionSessionStatus.FAILED
)

@Serializable
data class StatefulCollectionProgress(
    val status: String,
    val totalHarvested: Int,
    val totalScraped: Int,
    val totalSuccess: Int,
    val totalFailure: Int,
    val externalErrors: Int,
    val isHarvestingComplete: Boolean = false,
    val pauseReason: String? = null,
    val harvestError: String? = null,
    val build: String? = null,
    val canPause: Boolean = false,
    val canResume: Boolean = false
)

/** The outcome of a start request: a session, or the reason the source cannot serve the target. */
sealed interface StartCollectionOutcome {
    data class Started(val sessionId: String) : StartCollectionOutcome
    data class Rejected(val reason: String) : StartCollectionOutcome
}

/** Starts a session only once the source confirmed, through [check], that it can serve the target. */
class CheckedCollectionStart(
    private val start: StartCollectionUseCase,
    private val check: CollectionTargetCheck = CollectionTargetCheck { null },
) {
    suspend operator fun invoke(target: CollectionTarget): StartCollectionOutcome =
        check(target)?.let { StartCollectionOutcome.Rejected(it) } ?: StartCollectionOutcome.Started(start(target))
}

class CollectionService(
    private val getCollectedItemsUseCase: GetCollectedItemsUseCase,
    private val startCollection: CheckedCollectionStart,
    private val pauseCollectionUseCase: PauseCollectionUseCase,
    private val resumeCollectionUseCase: ResumeCollectionUseCase,
    private val getCollectionSessionUseCase: GetCollectionSessionUseCase,
    private val listCollectionSessionsUseCase: ListCollectionSessionsUseCase,
) {

    private val logger: Logger = LoggerFactory.getLogger(CollectionService::class.java)

    suspend fun getCollectedItems(urls: List<String>): List<CollectedBookInfos> {
        logger.info("Fetching collected items for {} url(s)", urls.size)
        val items = getCollectedItemsUseCase(urls)
        logger.info("Retrieved {} collected item(s) for {} url(s)", items.size, urls.size)
        return items
    }

    suspend fun startCollection(target: CollectionTarget): StartCollectionOutcome {
        logger.info("Starting collection for target='{}'", target)
        val outcome = startCollection.invoke(target)
        when (outcome) {
            is StartCollectionOutcome.Started -> logger.info("Started collection session '{}' for target='{}'", outcome.sessionId, target)
            is StartCollectionOutcome.Rejected -> logger.warn("Rejected collection for target='{}': {}", target, outcome.reason)
        }
        return outcome
    }

    suspend fun pauseCollection(sessionId: String): PauseOutcome {
        logger.info("Pausing collection session '{}'", sessionId)
        val outcome = pauseCollectionUseCase(sessionId)
        when (outcome) {
            PauseOutcome.Paused -> logger.info("Paused collection session '{}'", sessionId)
            is PauseOutcome.NotPaused ->
                logger.info("Collection session '{}' was not paused: it is now {}", sessionId, outcome.currentStatus)
        }
        return outcome
    }

    suspend fun resumeCollection(sessionId: String, concurrency: Int? = null, delayMs: Long? = null) {
        logger.info("Resuming collection session '{}' with overrides concurrency='{}' and delayMs='{}'", sessionId, concurrency, delayMs)
        resumeCollectionUseCase(sessionId, concurrency, delayMs)
        logger.info("Resumed collection session '{}'", sessionId)
    }

    suspend fun getCollectionSession(sessionId: String): CollectionSession? {
        logger.debug("Fetching collection session '{}'", sessionId)
        val session = getCollectionSessionUseCase(sessionId)
        if (session == null) {
            logger.warn("Collection session '{}' not found", sessionId)
        }
        return session
    }

    suspend fun listCollectionSessions(
        page: Int,
        pageSize: Int,
        status: String?,
        type: CollectionType?,
        dataSource: DataSource?,
        startDate: String?,
        endDate: String?,
        initiatedBy: String?
    ): CollectionSessionsPagedResponse {
        logger.info("Listing sessions page=$page, pageSize=$pageSize, status=$status, type=$type, dataSource=$dataSource, startDate=$startDate, endDate=$endDate, initiatedBy=$initiatedBy")
        val parsedStatus = status?.let {
            catch({ CollectionSessionStatus.valueOf(it.uppercase()) }) { null }
                ?: throw IllegalArgumentException("Invalid status: $it")
        }
        val pagedResult = listCollectionSessionsUseCase(
            CollectionSessionQuery(
                page = page,
                pageSize = pageSize,
                status = parsedStatus,
                type = type,
                dataSource = dataSource,
                startDate = startDate,
                endDate = endDate,
                initiatedBy = initiatedBy
            )
        )
        return pagedResult.toPagedResponse()
    }

    fun monitorSession(
        sessionId: String,
        pollIntervalMs: Long = MONITOR_POLL_INTERVAL_MS
    ): Flow<CollectionSession> = flow {
        logger.info("Started monitoring collection session '{}'", sessionId)
        while (true) {
            val session = getCollectionSession(sessionId) ?: error("Session not found")
            emit(session)

            val isTerminal = session.status in TERMINAL_STATUSES
            if (isTerminal) {
                logger.info(
                    "Stopped monitoring collection session '{}' with terminal status '{}'",
                    sessionId,
                    session.status
                )
                break
            }
            delay(pollIntervalMs.milliseconds)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun handleSessionProgressWebSocket(
        sessionId: String,
        sendProgress: suspend (StatefulCollectionProgress) -> Unit,
        closeSession: suspend (CloseReason) -> Unit,
        pollIntervalMs: Long = MONITOR_POLL_INTERVAL_MS
    ) {
        logger.info("Opened progress WebSocket for collection session '{}'", sessionId)
        try {
            monitorSession(sessionId, pollIntervalMs)
                .collect { session ->
                    logger.debug(
                        "Sending progress for session '{}': status={}, scraped={}, success={}, failure={}",
                        sessionId,
                        session.status,
                        session.totalScraped,
                        session.totalSuccess,
                        session.totalFailure
                    )
                    sendProgress(
                        StatefulCollectionProgress(
                            status = session.status.name,
                            totalHarvested = session.totalHarvested,
                            totalScraped = session.totalScraped,
                            totalSuccess = session.totalSuccess,
                            totalFailure = session.totalFailure,
                            externalErrors = session.externalErrors,
                            isHarvestingComplete = session.isHarvestingComplete,
                            pauseReason = session.pauseReason,
                            harvestError = session.harvestError,
                            build = session.build,
                            canPause = session.canPause,
                            canResume = session.canResume
                        )
                    )
                }
            logger.info("Closing progress WebSocket for session '{}' normally", sessionId)
            closeSession(CloseReason(NORMAL, "Session finished"))
        } catch (e: CancellationException) {
            logger.info("WebSocket streaming cancelled for session '{}' (client disconnected)", sessionId)
            throw e
        } catch (e: Exception) {
            logger.error("Error while streaming progress for session '{}', closing WebSocket", sessionId, e)
            closeSession(CloseReason(INTERNAL_ERROR, "The progress could not be read"))
        }
    }
}
