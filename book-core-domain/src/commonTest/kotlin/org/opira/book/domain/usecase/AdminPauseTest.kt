package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlin.time.Instant
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.PauseOutcome
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.session.SessionLeaseRevoker
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource

private val FINISHED_AT = Instant.fromEpochMilliseconds(1_700_000_000_000L)
private const val ENGINE_REASON = "1 page could not be fetched. Resume the session to retry them."

/** What an admin's pause answered and left behind: the stored session, the revoked leases and the paused events. */
private data class AfterAdminPause(
    val outcome: PauseOutcome,
    val session: CollectionSession,
    val revokedLeases: List<String>,
    val pausedEvents: List<String>,
)

/**
 * An admin pauses a session that the route saw as running (its `canPause` check passed). [meanwhile] is what happened
 * to the session between that check and the pause.
 */
private suspend fun adminPause(meanwhile: suspend FakeCollectionSessionRepository.(sessionId: String) -> Unit): AfterAdminPause {
    val repo = FakeCollectionSessionRepository()
    val revoked = mutableListOf<String>()
    val paused = mutableListOf<String>()
    val observer = object : ScrapingEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
        override suspend fun onSessionCompleted(sessionId: String) {}
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) { paused += sessionId }
    }
    val sessionId = repo.createSession(
        CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "Mystery",
            dataSource = DataSource.BOOKS_TO_SCRAPE,
            concurrency = 1,
            delayMs = 0L,
        )
    ).id
    repo.updateSessionStatus(sessionId, IN_PROGRESS)
    repo.meanwhile(sessionId)

    val outcome = pauseStatefulScraping(
        sessionId = sessionId,
        sessionRepository = repo,
        scrapingEngineObserver = observer,
        leaseRevoker = SessionLeaseRevoker { revoked += it },
    )
    return AfterAdminPause(outcome, repo.getSession(sessionId)!!, revoked, paused)
}

class AdminPauseTest : BehaviorSpec({

    Given("an admin pauses a running session") {
        When("nothing happened to it since the route checked it") {
            val after = adminPause { }

            Then("it is paused, with no reason, its lease is revoked and the pause is reported") {
                after.outcome shouldBe PauseOutcome.Paused
                after.session.status shouldBe PAUSED
                after.session.pauseReason shouldBe null
                after.revokedLeases shouldContainExactly listOf(after.session.id)
                after.pausedEvents shouldContainExactly listOf(after.session.id)
            }
        }

        When("the engine completed it after the route's check") {
            val after = adminPause { id ->
                updateSessionStatus(id, COMPLETED)
                updateSessionEnd(id, FINISHED_AT)
            }

            Then("it stays COMPLETED with its end date, and nothing is revoked or reported") {
                after.outcome shouldBe PauseOutcome.NotPaused(COMPLETED)
                after.session.status shouldBe COMPLETED
                after.session.endedAt shouldBe FINISHED_AT
                after.revokedLeases.shouldBeEmpty()
                after.pausedEvents.shouldBeEmpty()
            }
        }

        When("the engine failed it after the route's check") {
            val after = adminPause { id -> updateSessionStatus(id, CollectionSessionStatus.FAILED) }

            Then("it stays FAILED, and the caller is told so") {
                after.outcome shouldBe PauseOutcome.NotPaused(CollectionSessionStatus.FAILED)
                after.session.status shouldBe CollectionSessionStatus.FAILED
                after.pausedEvents.shouldBeEmpty()
            }
        }

        When("the engine paused it itself, with a reason, after the route's check") {
            val after = adminPause { id -> updateSessionStatus(id, PAUSED, ENGINE_REASON) }

            Then("the engine's pause and its reason are kept, and the pause is not reported twice") {
                after.outcome shouldBe PauseOutcome.NotPaused(PAUSED)
                after.session.status shouldBe PAUSED
                after.session.pauseReason shouldBe ENGINE_REASON
                after.pausedEvents.shouldBeEmpty()
            }
        }
    }
})
