package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.api.processApiIntegrationQueue
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.FAILED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private val leased = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

/** How the API engine runs into trouble, and so which of its automatic pauses it reaches. */
private enum class Trouble {
    /** The loop itself crashes (here: claiming pages fails). */
    LOOP_CRASH,

    /** The batch fails fatally (here: recording a fetched page fails). */
    FATAL_BATCH,

    /** A page cannot be fetched. */
    PAGE_NOT_FETCHED,
}

/**
 * A session store that can fail once, at the claim (the loop crashes) or at the first page update (the batch fails).
 * With [failedMeanwhile], someone fails the session just before the trouble: after the engine has read it.
 */
private class TroubledRepository(private val trouble: Trouble, private val failedMeanwhile: Boolean) :
    FakeCollectionSessionRepository() {
    private var failed = false

    suspend fun failSessionsIfAsked() {
        if (failedMeanwhile) sessions.keys.toList().forEach { updateSessionStatus(it, FAILED) }
    }

    private suspend fun failOnceIf(here: Trouble, what: String) {
        if (trouble == here && !failed) {
            failed = true
            failSessionsIfAsked()
            error(what)
        }
    }

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        failOnceIf(Trouble.LOOP_CRASH, "The database is unavailable")
        return super.claimPendingItems(sessionId, limit)
    }

    override suspend fun updateItemStatus(itemId: String, status: QueuedItemStatus, errorMessage: String?) {
        failOnceIf(Trouble.FATAL_BATCH, "The queue store is unavailable")
        super.updateItemStatus(itemId, status, errorMessage)
    }
}

/** The session after the run, and how many paused events the engine reported. */
private data class AfterTrouble(val session: CollectionSession, val pausedEvents: Int)

/**
 * Runs the API queue loop of a session in progress into [trouble]. With [failedMeanwhile], someone fails the session just
 * before the trouble, so the engine's automatic pause meets a session that is no longer pausable.
 */
private suspend fun runInto(trouble: Trouble, failedMeanwhile: Boolean): AfterTrouble {
    val repo = TroubledRepository(trouble, failedMeanwhile)
    var pausedEvents = 0
    val sessionId = repo.createSession(
        CollectionTarget.ApiCollection.SimpleIndexedQuery(
            initiatedBy = "admin-123",
            query = "Austen",
            dataSource = DataSource.GUTENBERG,
            concurrency = 1,
            delayMs = 0L,
        )
    ).id
    repo.updateSessionStatus(sessionId, IN_PROGRESS)
    repo.insertQueuedItems(listOf(ApiPage("page-0", sessionId, 0, PENDING, null)))

    val ports = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher {
            if (trouble == Trouble.PAGE_NOT_FETCHED) {
                repo.failSessionsIfAsked()
                ApiFetchResult.FatalError.GenericError("Gutendex did not answer in time")
            } else {
                ApiFetchResult.Success(emptyList())
            }
        }
        override val storer = CollectedBookStorer { ProcessReportModel() }
    }
    val state = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = leased
    }
    val observer = object : ApiIntegrationEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
        override suspend fun onSessionCompleted(sessionId: String) {}
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) { pausedEvents++ }
    }

    processApiIntegrationQueue(sessionId = sessionId, statePorts = state, executionPorts = ports, engineObserver = observer)
    return AfterTrouble(repo.getSession(sessionId)!!, pausedEvents)
}

class ApiAutomaticPauseTest : BehaviorSpec({

    Trouble.entries.forEach { trouble ->
        Given("an API session in progress that runs into $trouble") {
            When("it is still running") {
                val after = runInto(trouble, failedMeanwhile = false)

                Then("it pauses, with a reason, and says so") {
                    after.session.status shouldBe PAUSED
                    after.session.pauseReason.orEmpty().isNotBlank() shouldBe true
                    after.pausedEvents shouldBe 1
                }
            }

            When("someone has failed it meanwhile") {
                val after = runInto(trouble, failedMeanwhile = true)

                Then("it stays FAILED: an automatic pause never revives a session that is no longer pausable") {
                    after.session.status shouldBe FAILED
                    after.pausedEvents shouldBe 0
                }
            }
        }
    }

    Given("an API session whose loop crashes") {
        val after = runInto(Trouble.LOOP_CRASH, failedMeanwhile = false)

        Then("the pause reason says the queue processor crashed") {
            after.session.pauseReason.orEmpty() shouldContain "Queue processor crashed"
        }
    }
})
