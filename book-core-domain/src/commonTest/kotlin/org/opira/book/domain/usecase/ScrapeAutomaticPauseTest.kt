package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.scraping.processScrapingQueue
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.FAILED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private val scrapeLeases = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

/** How the scrape engine runs into trouble, and so which of its automatic pauses it reaches. */
private enum class ScrapeTrouble {
    /** The loop itself crashes (here: claiming URLs fails). */
    LOOP_CRASH,

    /** The batch fails fatally (here: storing the books fails). */
    FATAL_BATCH,

    /** The source refuses a page: the batch reports an external error. */
    EXTERNAL_ERRORS,
}

/** A session store whose first claim fails when the loop is to crash, with [meanwhile] happening just before. */
private class ScrapeTroubleRepository(private val trouble: ScrapeTrouble, private val meanwhile: Meanwhile) :
    StaleReadRepository() {
    private var crashed = false

    suspend fun meanwhileHappens() = happen(meanwhile)

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        if (trouble == ScrapeTrouble.LOOP_CRASH && !crashed) {
            crashed = true
            meanwhileHappens()
            error("The database is unavailable")
        }
        return super.claimPendingItems(sessionId, limit)
    }
}

/** The session after the run, and how many paused events the engine reported. */
private data class AfterScrapeTrouble(val session: CollectionSession, val pausedEvents: Int)

/** Runs the scrape queue loop of a session in progress into [trouble], with [meanwhile] happening just before it. */
private suspend fun scrapeInto(trouble: ScrapeTrouble, meanwhile: Meanwhile): AfterScrapeTrouble {
    val repo = ScrapeTroubleRepository(trouble, meanwhile)
    var pausedEvents = 0

    val ports = object : ScrapingExecutionPorts {
        override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
        override val converter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { route -> AccessRefusedError("refused", route.url) }
        }
        override val bookStorer = CollectedBookStorer {
            when (trouble) {
                ScrapeTrouble.FATAL_BATCH -> {
                    repo.meanwhileHappens()
                    error("The book store is unavailable")
                }
                ScrapeTrouble.EXTERNAL_ERRORS -> {
                    repo.meanwhileHappens()
                    StoreOutcome.Stored(ProcessReportModel(externalErrorsCount = 1))
                }
                ScrapeTrouble.LOOP_CRASH -> StoreOutcome.Stored(ProcessReportModel())
            }
        }
        override val failureHandler = HarvestingFailureHandler { _, error -> throw error }
    }
    val state = object : ScrapingStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = scrapeLeases
    }
    val observer = object : ScrapingEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
        override suspend fun onSessionCompleted(sessionId: String) {}
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) { pausedEvents++ }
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
    repo.markHarvestingComplete(sessionId, null)
    repo.updateSessionStatus(sessionId, IN_PROGRESS)
    repo.insertQueuedItems(listOf(ScrapeUrl("url-0", sessionId, "https://books.toscrape.com/0", null, PENDING, null)))

    processScrapingQueue(sessionId = sessionId, workerId = "worker", statePorts = state, executionPorts = ports, engineObserver = observer)
    return AfterScrapeTrouble(repo.stored(sessionId), pausedEvents)
}

class ScrapeAutomaticPauseTest : BehaviorSpec({

    ScrapeTrouble.entries.forEach { trouble ->
        Given("a scrape session in progress that runs into $trouble") {
            When("it is still running") {
                val after = scrapeInto(trouble, Meanwhile.NOTHING)

                Then("it pauses, with a reason, and says so") {
                    after.session.status shouldBe PAUSED
                    after.session.pauseReason.orEmpty().isNotBlank() shouldBe true
                    after.pausedEvents shouldBe 1
                }
            }

            When("someone has failed it meanwhile") {
                val after = scrapeInto(trouble, Meanwhile.FAILED)

                Then("it stays FAILED") {
                    after.session.status shouldBe FAILED
                    after.pausedEvents shouldBe 0
                }
            }

            When("someone fails it right after the engine has checked it") {
                val after = scrapeInto(trouble, Meanwhile.FAILED_AFTER_THE_CHECK)

                Then("it still stays FAILED: the pause and its check are one step") {
                    after.session.status shouldBe FAILED
                    after.pausedEvents shouldBe 0
                }
            }
        }
    }
})
