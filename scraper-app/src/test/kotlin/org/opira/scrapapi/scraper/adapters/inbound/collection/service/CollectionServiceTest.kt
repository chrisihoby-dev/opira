package org.opira.scrapapi.scraper.adapters.inbound.collection.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.websocket.CloseReason
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import kotlinx.coroutines.flow.toList
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.GetCollectedItemsUseCase
import org.opira.book.application.ports.inbound.collection.GetCollectionSessionUseCase
import org.opira.book.application.ports.inbound.collection.ListCollectionSessionsUseCase
import org.opira.book.application.ports.inbound.collection.PauseCollectionUseCase
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.inbound.collection.ResumeCollectionUseCase
import org.opira.book.application.ports.inbound.collection.StartCollectionUseCase
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.scrapapi.scraper.application.ports.outbound.catalog.CollectionTargetCheck

private const val TEST_FAST_POLL_INTERVAL_MS = 1L
private const val EXPECTED_TRANSITION_EMISSIONS_COUNT = 4
private const val EXPECTED_MULTI_PAUSE_EMISSIONS_COUNT = 6
private const val EXPECTED_WEBSOCKET_PROGRESS_COUNT = 3
private const val EXPECTED_SINGLE_EMISSION_COUNT = 1
private const val DEFAULT_PAGE_SIZE = 10
private const val TEST_TOTAL_HARVESTED = 10
private const val TEST_TOTAL_SCRAPED = 5
private const val TEST_TOTAL_SUCCESS = 5
private const val TEST_TOTAL_FAILURE = 0
private const val TEST_EXTERNAL_ERRORS = 0
private const val TEST_CONCURRENCY = 2
private const val TEST_DELAY_MS = 100L
private const val TEST_START_EPOCH_MS = 1000L

private fun createFakeSession(
    id: String = "session-test-id",
    status: CollectionSessionStatus = CollectionSessionStatus.IN_PROGRESS,
    pauseReason: String? = null,
    build: String? = null
): CollectionSession = CollectionSession.WebScrape.SearchSession(
    id = id,
    initiatedBy = "test-user",
    searchQuery = "kotlin",
    dataSource = DataSource.BOOKS_TO_SCRAPE,
    concurrency = TEST_CONCURRENCY,
    delayMs = TEST_DELAY_MS,
    status = status,
    startedAt = Instant.fromEpochMilliseconds(TEST_START_EPOCH_MS),
    endedAt = null,
    totalHarvested = TEST_TOTAL_HARVESTED,
    totalScraped = TEST_TOTAL_SCRAPED,
    totalSuccess = TEST_TOTAL_SUCCESS,
    totalFailure = TEST_TOTAL_FAILURE,
    externalErrors = TEST_EXTERNAL_ERRORS,
    isHarvestingComplete = false,
    pauseReason = pauseReason,
    harvestError = null,
    build = build
)

class CollectionServiceTest : BehaviorSpec({

    val dummyGetCollectedItems = GetCollectedItemsUseCase { emptyList() }
    val dummyStartCollection = StartCollectionUseCase { "new-session-id" }
    val dummyPauseCollection = PauseCollectionUseCase { PauseOutcome.Paused }
    val dummyResumeCollection = ResumeCollectionUseCase { _, _, _ -> }
    val dummyListSessions = ListCollectionSessionsUseCase {
        CollectionSessionPagedResult(
            items = emptyList(),
            currentPage = 1,
            pageSize = DEFAULT_PAGE_SIZE,
            totalCount = 0L,
            totalPages = 0,
            hasNext = false,
            hasPrevious = false
        )
    }

    Given("CollectionService session monitoring") {

        When("monitoring a session that transitions through PAUSED and resumes to COMPLETED") {
            val sessionId = "transitioning-session-id"
            val statuses = listOf(
                CollectionSessionStatus.IN_PROGRESS,
                CollectionSessionStatus.PAUSED,
                CollectionSessionStatus.IN_PROGRESS,
                CollectionSessionStatus.COMPLETED
            )
            var callIndex = 0
            val fakeGetSession = GetCollectionSessionUseCase {
                val currentStatus = statuses[callIndex.coerceAtMost(statuses.lastIndex)]
                val pauseReason = if (currentStatus == CollectionSessionStatus.PAUSED) "Rate limited" else null
                callIndex++
                createFakeSession(id = sessionId, status = currentStatus, pauseReason = pauseReason)
            }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            val emittedSessions = service.monitorSession(
                sessionId = sessionId,
                pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
            ).toList()

            Then("it does not terminate on PAUSED and emits all statuses until reaching COMPLETED") {
                emittedSessions.size shouldBe EXPECTED_TRANSITION_EMISSIONS_COUNT
                emittedSessions.map { it.status } shouldBe statuses
                emittedSessions[1].pauseReason shouldBe "Rate limited"
            }
        }

        When("monitoring a session that remains paused for multiple poll cycles before resuming") {
            val sessionId = "multi-pause-session-id"
            val statuses = listOf(
                CollectionSessionStatus.IN_PROGRESS,
                CollectionSessionStatus.PAUSED,
                CollectionSessionStatus.PAUSED,
                CollectionSessionStatus.PAUSED,
                CollectionSessionStatus.IN_PROGRESS,
                CollectionSessionStatus.COMPLETED
            )
            var callIndex = 0
            val fakeGetSession = GetCollectionSessionUseCase {
                val currentStatus = statuses[callIndex.coerceAtMost(statuses.lastIndex)]
                val pauseReason = if (currentStatus == CollectionSessionStatus.PAUSED) "Rate limited" else null
                callIndex++
                createFakeSession(id = sessionId, status = currentStatus, pauseReason = pauseReason)
            }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            val emittedSessions = service.monitorSession(
                sessionId = sessionId,
                pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
            ).toList()

            Then("it continuously emits during all paused cycles and finishes on completion") {
                emittedSessions.size shouldBe EXPECTED_MULTI_PAUSE_EMISSIONS_COUNT
                emittedSessions.map { it.status } shouldBe statuses
            }
        }

        When("monitoring a session that starts in a terminal status") {
            val terminalStatuses = listOf(
                CollectionSessionStatus.COMPLETED,
                CollectionSessionStatus.PARTIALLY_COMPLETED,
                CollectionSessionStatus.FAILED
            )

            terminalStatuses.forEach { terminalStatus ->
                val sessionId = "terminal-${terminalStatus.name.lowercase()}-id"
                val fakeGetSession = GetCollectionSessionUseCase {
                    createFakeSession(id = sessionId, status = terminalStatus)
                }

                val service = CollectionService(
                    getCollectedItemsUseCase = dummyGetCollectedItems,
                    startCollection = CheckedCollectionStart(dummyStartCollection),
                    pauseCollectionUseCase = dummyPauseCollection,
                    resumeCollectionUseCase = dummyResumeCollection,
                    getCollectionSessionUseCase = fakeGetSession,
                    listCollectionSessionsUseCase = dummyListSessions
                )

                val emitted = service.monitorSession(
                    sessionId = sessionId,
                    pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
                ).toList()

                Then("it terminates after emitting the terminal status '$terminalStatus'") {
                    emitted.size shouldBe EXPECTED_SINGLE_EMISSION_COUNT
                    emitted.single().status shouldBe terminalStatus
                }
            }
        }

        When("monitoring a session that does not exist") {
            val sessionId = "non-existent-session-id"
            val fakeGetSession = GetCollectionSessionUseCase { null }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            Then("it throws an IllegalStateException") {
                shouldThrow<IllegalStateException> {
                    service.monitorSession(
                        sessionId = sessionId,
                        pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
                    ).toList()
                }
            }
        }

        When("streaming session progress over WebSocket") {
            val sessionId = "ws-session-id"
            val statuses = listOf(
                CollectionSessionStatus.IN_PROGRESS,
                CollectionSessionStatus.PAUSED,
                CollectionSessionStatus.COMPLETED
            )
            var callIndex = 0
            val fakeGetSession = GetCollectionSessionUseCase {
                val currentStatus = statuses[callIndex.coerceAtMost(statuses.lastIndex)]
                val pauseReason = if (currentStatus == CollectionSessionStatus.PAUSED) "Access refused" else null
                callIndex++
                createFakeSession(id = sessionId, status = currentStatus, pauseReason = pauseReason)
            }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            val receivedProgressList = mutableListOf<StatefulCollectionProgress>()
            var closedReason: CloseReason? = null

            service.handleSessionProgressWebSocket(
                sessionId = sessionId,
                sendProgress = { receivedProgressList.add(it) },
                closeSession = { closedReason = it },
                pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
            )

            Then("it streams progress through PAUSED and cleanly closes with NORMAL reason only on completion") {
                receivedProgressList.size shouldBe EXPECTED_WEBSOCKET_PROGRESS_COUNT
                receivedProgressList.map { it.status } shouldBe listOf("IN_PROGRESS", "PAUSED", "COMPLETED")

                val pausedProgress = receivedProgressList[1]
                pausedProgress.canPause shouldBe false
                pausedProgress.canResume shouldBe true
                pausedProgress.pauseReason shouldBe "Access refused"

                closedReason?.knownReason shouldBe CloseReason.Codes.NORMAL
                closedReason?.message shouldBe "Session finished"
            }
        }

        When("streaming progress of a session whose build is recorded after it started") {
            val sessionId = "runtime-session-id"
            var polls = 0
            val fakeGetSession = GetCollectionSessionUseCase {
                polls++
                if (polls == 1) {
                    createFakeSession(id = sessionId, status = CollectionSessionStatus.IN_PROGRESS)
                } else {
                    createFakeSession(
                        id = sessionId,
                        status = CollectionSessionStatus.COMPLETED,
                        build = "eddc036f (dirty)"
                    )
                }
            }
            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )
            val received = mutableListOf<StatefulCollectionProgress>()

            service.handleSessionProgressWebSocket(
                sessionId = sessionId,
                sendProgress = { received.add(it) },
                closeSession = { },
                pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
            )

            Then("the stream carries it as soon as it exists, and null before") {
                received.map { it.build } shouldBe listOf(null, "eddc036f (dirty)")
            }
        }

        When("WebSocket streaming encounters an unexpected error") {
            val sessionId = "error-session-id"
            val fakeGetSession = GetCollectionSessionUseCase { null }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            var closedReason: CloseReason? = null
            service.handleSessionProgressWebSocket(
                sessionId = sessionId,
                sendProgress = { },
                closeSession = { closedReason = it },
                pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
            )

            Then("it closes the WebSocket with INTERNAL_ERROR") {
                closedReason?.knownReason shouldBe CloseReason.Codes.INTERNAL_ERROR
            }
        }

        When("WebSocket streaming coroutine is cancelled by client disconnect") {
            val sessionId = "cancel-session-id"
            val fakeGetSession = GetCollectionSessionUseCase {
                createFakeSession(id = sessionId, status = CollectionSessionStatus.IN_PROGRESS)
            }

            val service = CollectionService(
                getCollectedItemsUseCase = dummyGetCollectedItems,
                startCollection = CheckedCollectionStart(dummyStartCollection),
                pauseCollectionUseCase = dummyPauseCollection,
                resumeCollectionUseCase = dummyResumeCollection,
                getCollectionSessionUseCase = fakeGetSession,
                listCollectionSessionsUseCase = dummyListSessions
            )

            var closeSessionInvoked = false
            Then("it rethrows CancellationException without swallowing and does not close session") {
                shouldThrow<CancellationException> {
                    service.handleSessionProgressWebSocket(
                        sessionId = sessionId,
                        sendProgress = { throw CancellationException("Client disconnected") },
                        closeSession = { closeSessionInvoked = true },
                        pollIntervalMs = TEST_FAST_POLL_INTERVAL_MS
                    )
                }
                closeSessionInvoked shouldBe false
            }
        }
    }

    Given("a start request checked against its source") {
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "user-1",
            searchQuery = "Austen",
            dataSource = DataSource.BOOKS_TO_SCRAPE,
        )
        var started = 0
        fun serviceWith(check: CollectionTargetCheck) = CollectionService(
            getCollectedItemsUseCase = dummyGetCollectedItems,
            startCollection = CheckedCollectionStart(StartCollectionUseCase { started++; "new-session-id" }, check),
            pauseCollectionUseCase = dummyPauseCollection,
            resumeCollectionUseCase = dummyResumeCollection,
            getCollectionSessionUseCase = GetCollectionSessionUseCase { null },
            listCollectionSessionsUseCase = dummyListSessions,
        )

        When("the source cannot serve the target") {
            started = 0
            val outcome = serviceWith { "books.toscrape.com has no category matching 'Austen'." }.startCollection(target)

            Then("it is rejected with the reason, and no session is created") {
                outcome shouldBe StartCollectionOutcome.Rejected("books.toscrape.com has no category matching 'Austen'.")
                started shouldBe 0
            }
        }

        When("the source can serve it") {
            started = 0
            val outcome = serviceWith { null }.startCollection(target)

            Then("the session starts") {
                outcome shouldBe StartCollectionOutcome.Started("new-session-id")
                started shouldBe 1
            }
        }
    }
})
