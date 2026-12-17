package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlin.time.Instant
import org.opira.book.application.ports.inbound.collection.ReconcileOrphanedSessionsUseCase
import org.opira.book.application.ports.inbound.collection.ReconciliationSummary
import org.opira.book.application.ports.outbound.collection.session.ActiveCollectionSessionsFetcher
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionFailureRecorder
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionPauseCasUpdater
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRevoker
import org.opira.book.application.usecase.collection.session.reconcileOrphanedSessions
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection.LabelValueIndexedQuery
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape.SearchSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES

private const val TEST_TIMESTAMP_MS = 1_700_000_000_000L
private const val PENDING_ERROR =
    "Session aborted: Server terminated before collection could begin."
private const val RESTART_REASON =
    "Interrupted by server restart — ready to resume"

class ReconcileOrphanedSessionsTest : BehaviorSpec({

    val fixedInstant = Instant.fromEpochMilliseconds(TEST_TIMESTAMP_MS)

    fun createGutenbergSearchSession(
        id: String,
        status: CollectionSessionStatus,
        isHarvestingComplete: Boolean
    ) = SearchSession(
        id = id,
        initiatedBy = "admin",
        searchQuery = "classics",
        dataSource = DataSource.BOOKS_TO_SCRAPE,
        concurrency = 2,
        delayMs = 100L,
        status = status,
        startedAt = fixedInstant,
        endedAt = null,
        totalHarvested = 0,
        totalScraped = 0,
        totalSuccess = 0,
        totalFailure = 0,
        externalErrors = 0,
        isHarvestingComplete = isHarvestingComplete,
        pauseReason = null,
        harvestError = null
    )

    fun createGoogleBooksApiSession(
        id: String,
        status: CollectionSessionStatus
    ) = LabelValueIndexedQuery(
        id = id,
        initiatedBy = "admin",
        searchLabel = "isbn",
        searchValue = "9781234567890",
        dataSource = DataSource.GOOGLE_BOOKS,
        concurrency = 2,
        delayMs = 100L,
        status = status,
        startedAt = fixedInstant,
        endedAt = null,
        totalHarvested = 0,
        totalScraped = 0,
        totalSuccess = 0,
        totalFailure = 0,
        externalErrors = 0,
        isHarvestingComplete = false,
        pauseReason = null,
        harvestError = null
    )

    Given("No active sessions exist in the system") {
        val activeSessions = emptyList<CollectionSession>()
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { activeSessions }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("it returns an empty reconciliation summary with zero side effects") {
                summary shouldBe ReconciliationSummary.EMPTY
                revokedLeases.isEmpty() shouldBe true
                pausedSessions.isEmpty() shouldBe true
                failedSessions.isEmpty() shouldBe true
            }
        }
    }

    Given("A search session interrupted after catalog harvesting completed (resumable scraping queue)") {
        val session =
            createGutenbergSearchSession(
                id = "search-2",
                status = CollectionSessionStatus.IN_PROGRESS,
                isHarvestingComplete = true
            )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { listOf(session) }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("the session lease is revoked and session is transitioned to PAUSED for resume") {
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 1, failedCount = 0)
                revokedLeases shouldContainExactly listOf("search-2")
                failedSessions.isEmpty() shouldBe true
                pausedSessions.size shouldBe 1
                val (pausedId, reason) = pausedSessions.first()
                pausedId shouldBe "search-2"
                reason shouldBe RESTART_REASON
            }
        }
    }

    Given("A Gutenberg session interrupted during harvesting (resumable catalog)") {
        val session =
            createGutenbergSearchSession(
                id = "gutenberg-1",
                status = CollectionSessionStatus.HARVESTING,
                isHarvestingComplete = false
            )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { listOf(session) }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("the session lease is revoked and session is transitioned to PAUSED") {
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 1, failedCount = 0)
                revokedLeases shouldContainExactly listOf("gutenberg-1")
                failedSessions.isEmpty() shouldBe true
                pausedSessions.size shouldBe 1
                pausedSessions.first().first shouldBe "gutenberg-1"
                pausedSessions.first().second shouldBe RESTART_REASON
            }
        }
    }

    Given("An API collection session interrupted in progress") {
        val session =
            createGoogleBooksApiSession(
                id = "google-1",
                status = CollectionSessionStatus.IN_PROGRESS
            )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { listOf(session) }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("the session lease is revoked and session is transitioned to PAUSED") {
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 1, failedCount = 0)
                revokedLeases shouldContainExactly listOf("google-1")
                failedSessions.isEmpty() shouldBe true
                pausedSessions.size shouldBe 1
                pausedSessions.first().first shouldBe "google-1"
                pausedSessions.first().second shouldBe RESTART_REASON
            }
        }
    }

    Given("A session left in PENDING before collection ever began") {
        val session =
            createGutenbergSearchSession(
                id = "pending-1",
                status = CollectionSessionStatus.PENDING,
                isHarvestingComplete = false
            )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { listOf(session) }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("the session is marked FAILED with a diagnostic abort error") {
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 0, failedCount = 1)
                revokedLeases shouldContainExactly listOf("pending-1")
                pausedSessions.isEmpty() shouldBe true
                failedSessions.size shouldBe 1
                val (failedId, error, endedAt) = failedSessions.first()
                failedId shouldBe "pending-1"
                error shouldBe PENDING_ERROR
                endedAt shouldBe fixedInstant
            }
        }
    }

    Given("Multiple heterogeneous active sessions") {
        val sessions = listOf(
            createGutenbergSearchSession(
                id = "s-1",
                status = CollectionSessionStatus.PENDING,
                isHarvestingComplete = false
            ),
            createGutenbergSearchSession(
                id = "s-2",
                status = CollectionSessionStatus.IN_PROGRESS,
                isHarvestingComplete = true
            ),
            createGutenbergSearchSession(
                id = "s-3",
                status = CollectionSessionStatus.IN_PROGRESS,
                isHarvestingComplete = true
            )
        )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { sessions }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("it accurately tallies paused and failed sessions and revokes all leases") {
                summary shouldBe ReconciliationSummary(totalReconciled = 3, pausedCount = 2, failedCount = 1)
                revokedLeases shouldContainExactly listOf("s-1", "s-2", "s-3")
                pausedSessions.map { it.first } shouldContainExactly listOf("s-2", "s-3")
                failedSessions.map { it.first } shouldContainExactly listOf("s-1")
            }
        }
    }

    Given("active sessions being reconciled by the background watchdog due to worker heartbeat timeout") {
        val sessions = listOf(
            createGutenbergSearchSession(
                id = "timeout-1",
                status = CollectionSessionStatus.PENDING,
                isHarvestingComplete = false
            ),
            createGutenbergSearchSession(
                id = "timeout-2",
                status = CollectionSessionStatus.IN_PROGRESS,
                isHarvestingComplete = true
            )
        )
        val revokedLeases = mutableListOf<String>()
        val pausedSessions = mutableListOf<Pair<String, String?>>()
        val failedSessions = mutableListOf<Triple<String, String, Instant>>()

        val fetcher = ActiveCollectionSessionsFetcher { sessions }
        val pauser = CollectionSessionPauseCasUpdater { id, _, reason ->
            pausedSessions.add(id to reason)
            true
        }
        val failureRecorder = CollectionSessionFailureRecorder { id, _, error, endedAt ->
            failedSessions.add(Triple(id, error, endedAt))
        }
        val leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }

        When("reconcileOrphanedSessions is invoked with heartbeat timeout reason") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                pauseReason = ReconcileOrphanedSessionsUseCase.HEARTBEAT_TIMEOUT_PAUSE_REASON,
                fetchActiveSessions = fetcher,
                pauser = pauser,
                recordFailure = failureRecorder,
                leaseRevoker = leaseRevoker
            )

            Then("it applies worker heartbeat timeout reasons to paused and failed sessions") {
                summary shouldBe ReconciliationSummary(totalReconciled = 2, pausedCount = 1, failedCount = 1)
                revokedLeases shouldContainExactly listOf("timeout-1", "timeout-2")
                pausedSessions shouldContainExactly listOf(
                    "timeout-2" to ReconcileOrphanedSessionsUseCase.HEARTBEAT_TIMEOUT_PAUSE_REASON
                )
                failedSessions.map { it.first to it.second } shouldContainExactly listOf(
                    "timeout-1" to "Session aborted: Worker heartbeat lost before collection could begin."
                )
            }
        }
    }

    Given("a session that finished on its own after the reconciler fetched it as running") {
        val session = createGutenbergSearchSession(
            id = "finished-meanwhile",
            status = CollectionSessionStatus.IN_PROGRESS,
            isHarvestingComplete = true
        )
        val revokedLeases = mutableListOf<String>()
        val pauseAttempts = mutableListOf<Set<CollectionSessionStatus>>()
        val failedSessions = mutableListOf<String>()

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = ActiveCollectionSessionsFetcher { listOf(session) },
                // The store now holds COMPLETED, so the compare-and-pause finds nothing to pause.
                pauser = CollectionSessionPauseCasUpdater { _, expectedAnyOf, _ ->
                    pauseAttempts += expectedAnyOf
                    false
                },
                recordFailure = CollectionSessionFailureRecorder { id, _, _, _ -> failedSessions.add(id) },
                leaseRevoker = SessionLeaseRevoker { id -> revokedLeases.add(id) }
            )

            Then("it asks to pause it only from a pausable status, and counts it as neither paused nor failed") {
                pauseAttempts shouldContainExactly listOf(PAUSABLE_STATUSES)
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 0, failedCount = 0)
                failedSessions shouldBe emptyList()
                revokedLeases shouldContainExactly listOf("finished-meanwhile")
            }
        }
    }

    Given("a pending session that a worker started after the reconciler fetched it as abandoned") {
        val session = createGutenbergSearchSession(
            id = "started-meanwhile",
            status = CollectionSessionStatus.PENDING,
            isHarvestingComplete = false
        )
        val failureAttempts = mutableListOf<CollectionSessionStatus>()

        When("reconcileOrphanedSessions is invoked") {
            val summary = reconcileOrphanedSessions(
                currentInstant = fixedInstant,
                fetchActiveSessions = ActiveCollectionSessionsFetcher { listOf(session) },
                pauser = CollectionSessionPauseCasUpdater { _, _, _ -> true },
                // The store now holds HARVESTING, so the conditional failure finds nothing to fail.
                recordFailure = CollectionSessionFailureRecorder { _, expected, _, _ ->
                    failureAttempts.add(expected)
                    false
                },
                leaseRevoker = SessionLeaseRevoker { }
            )

            Then("it asks to fail it only from the status it read, and counts it as neither paused nor failed") {
                failureAttempts shouldContainExactly listOf(CollectionSessionStatus.PENDING)
                summary shouldBe ReconciliationSummary(totalReconciled = 1, pausedCount = 0, failedCount = 0)
            }
        }
    }
})
