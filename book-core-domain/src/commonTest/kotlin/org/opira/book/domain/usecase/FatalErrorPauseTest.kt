package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.scraping.processScrapingQueue
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private const val FATAL_BATCH = 6
private const val FIRST_ATTEMPT = 1

private val fatalErrorObserver = object : ScrapingEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val fatalErrorLeases = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

/** A repository whose queue claim fails, to exercise the fatal error that escapes the batch handler. */
private class FailingClaimRepository : FakeCollectionSessionRepository() {
    var claimCalls = 0
        private set

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        claimCalls++
        error("The database is unavailable")
    }
}

/**
 * Runs one queue loop that hits a fatal error, so the pause decision is exercised for a given harvest state.
 * With [claimFails] the error is raised while claiming items (loop level); otherwise the storer throws (batch level).
 * [onAttemptStart] lets a test change the world between attempts (e.g. someone else failing the session).
 */
private class FatalErrorRun(
    private val harvestComplete: Boolean,
    claimFails: Boolean = false,
    onAttemptStart: suspend (attemptNumber: Int, run: FatalErrorRun) -> Unit = { _, _ -> },
) {
    val repo: FakeCollectionSessionRepository =
        if (claimFails) FailingClaimRepository() else FakeCollectionSessionRepository()
    val attempted = mutableListOf<String>()
    lateinit var sessionId: String

    val claimCalls: Int
        get() = when (val failing = repo) {
            is FailingClaimRepository -> failing.claimCalls
            else -> 0
        }

    private val ports = object : ScrapingExecutionPorts {
        override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
        override val converter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { route ->
                attempted += route.url
                onAttemptStart(attempted.size, this@FatalErrorRun)
                AccessRefusedError("refused", route.url)
            }
        }
        override val bookStorer = CollectedBookStorer { error("The book store is unavailable") }
        override val failureHandler = HarvestingFailureHandler { _, _ -> }
    }
    private val state = object : ScrapingStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = fatalErrorLeases
    }

    suspend fun run(): FatalErrorRun {
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "dickens",
            dataSource = DataSource.BOOKS_TO_SCRAPE,
            concurrency = 1,
            delayMs = 0L,
        )
        sessionId = repo.createSession(target).id
        if (harvestComplete) repo.markHarvestingComplete(sessionId, null)
        repo.updateSessionStatus(
            sessionId,
            if (harvestComplete) CollectionSessionStatus.IN_PROGRESS else CollectionSessionStatus.HARVESTING,
        )
        repo.insertQueuedItems(
            (0 until FATAL_BATCH).map {
                ScrapeUrl("item-$it", sessionId, "https://example.org/ebooks/$it", "ean-$it", PENDING, null)
            }
        )
        processScrapingQueue(
            sessionId = sessionId,
            workerId = "worker",
            statePorts = state,
            executionPorts = ports,
            engineObserver = fatalErrorObserver,
        )
        return this
    }

    suspend fun finalSession() = repo.getSession(sessionId)!!
}

class FatalErrorPauseTest : BehaviorSpec({

    Given("a session whose harvest is still running and whose batch fails fatally") {
        val run = FatalErrorRun(harvestComplete = false).run()

        When("the fatal error happens") {
            val finalSession = run.finalSession()

            Then("it pauses immediately with the explicit reason, since every source's harvest can resume") {
                run.attempted.size shouldBe FATAL_BATCH
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.pauseReason!! shouldContain "Fatal error during scraping batch"
            }

            Then("every URL is back in the queue and none is left in flight") {
                run.repo.queuedItems.values.map { it.status }.toSet() shouldBe setOf(PENDING)
            }
        }
    }

    Given("a session whose harvest is complete and whose batch fails fatally") {
        val run = FatalErrorRun(harvestComplete = true).run()

        When("the fatal error happens") {
            Then("it pauses immediately") {
                run.attempted.size shouldBe FATAL_BATCH
                run.finalSession().status shouldBe CollectionSessionStatus.PAUSED
            }
        }
    }

    Given("a session that is externally marked FAILED while a batch fails fatally") {
        val run = FatalErrorRun(harvestComplete = true, onAttemptStart = { attempt, self ->
            if (attempt == FIRST_ATTEMPT) self.repo.updateSessionStatus(self.sessionId, CollectionSessionStatus.FAILED)
        }).run()

        When("the fatal error is handled") {
            Then("the terminal status is not overwritten by a pause, and the loop stops") {
                run.finalSession().status shouldBe CollectionSessionStatus.FAILED
                run.attempted.size shouldBe FATAL_BATCH
            }
        }
    }

    Given("a session whose harvest is still running and whose queue cannot be claimed") {
        val run = FatalErrorRun(harvestComplete = false, claimFails = true).run()

        When("the loop-level fatal error happens") {
            Then("it pauses immediately instead of retrying") {
                run.claimCalls shouldBe 1
                run.finalSession().status shouldBe CollectionSessionStatus.PAUSED
                run.finalSession().pauseReason!! shouldContain "Fatal error"
            }
        }
    }

    Given("a session whose harvest is complete and whose queue cannot be claimed") {
        val run = FatalErrorRun(harvestComplete = true, claimFails = true).run()

        When("the loop-level fatal error happens") {
            Then("it pauses immediately") {
                run.claimCalls shouldBe 1
                run.finalSession().status shouldBe CollectionSessionStatus.PAUSED
            }
        }
    }
})
