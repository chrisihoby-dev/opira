package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.scraping.HarvestingFailureHandler
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingExecutionPorts
import org.opira.book.application.ports.outbound.collection.scraping.ScrapingStatePorts
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.processApiIntegrationQueue
import org.opira.book.application.usecase.collection.scraping.processScrapingQueue
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.HARVESTED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private const val QUEUED_URLS = 3

private val alwaysLeased = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

/**
 * A session store where an admin pauses the session while the queue loop claims its first batch: after the loop has
 * read the session, before it writes the next status. That is the window in which a pause used to be overwritten.
 */
private class PausedDuringClaimRepository(private val pauses: Boolean) : FakeCollectionSessionRepository() {
    private var paused = false

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        if (pauses && !paused) {
            paused = true
            updateSessionStatus(sessionId, PAUSED)
        }
        return super.claimPendingItems(sessionId, limit)
    }
}

/** What a queue loop left behind. */
private data class QueueOutcome(
    val status: CollectionSessionStatus,
    val ended: Boolean,
    val completedEvents: Int,
    val scrapedUrls: List<String>,
    val queueStatuses: Set<QueuedItemStatus>,
)

/** One run of the scraping queue loop over a session in [startStatus] with [queued] URLs waiting. */
private suspend fun runScrapingQueue(startStatus: CollectionSessionStatus, queued: Int, pauses: Boolean): QueueOutcome {
    val repo = PausedDuringClaimRepository(pauses)
    val scraped = mutableListOf<String>()
    var completedEvents = 0

    val observer = object : ScrapingEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
        override suspend fun onSessionCompleted(sessionId: String) { completedEvents++ }
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) {}
    }
    val ports = object : ScrapingExecutionPorts {
        override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
        override val converter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { route ->
                scraped += route.url
                AccessRefusedError("not needed here", route.url)
            }
        }
        override val bookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }
        override val failureHandler = HarvestingFailureHandler { _, error -> throw error }
    }
    val state = object : ScrapingStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = alwaysLeased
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
    repo.updateSessionStatus(sessionId, startStatus)
    repo.insertQueuedItems(
        (0 until queued).map { ScrapeUrl("url-$it", sessionId, "https://books.toscrape.com/$it", null, PENDING, null) }
    )

    processScrapingQueue(sessionId = sessionId, workerId = "worker", statePorts = state, executionPorts = ports, engineObserver = observer)

    val after = repo.getSession(sessionId)!!
    return QueueOutcome(
        status = after.status,
        ended = after.endedAt != null,
        completedEvents = completedEvents,
        scrapedUrls = scraped,
        queueStatuses = repo.queuedItems.values.map { it.status }.toSet(),
    )
}

/** One run of the API queue loop over a session in progress whose queue is empty. */
private suspend fun runEmptyApiQueue(pauses: Boolean): QueueOutcome {
    val repo = PausedDuringClaimRepository(pauses)
    var completedEvents = 0

    val observer = object : ApiIntegrationEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
        override suspend fun onSessionCompleted(sessionId: String) { completedEvents++ }
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) {}
    }
    val ports = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher { ApiFetchResult.Success(emptyList()) }
        override val storer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }
    }
    val state = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = alwaysLeased
    }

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

    processApiIntegrationQueue(sessionId = sessionId, workerId = "worker", statePorts = state, executionPorts = ports, engineObserver = observer)

    val after = repo.getSession(sessionId)!!
    return QueueOutcome(after.status, after.endedAt != null, completedEvents, emptyList(), emptySet())
}

class PauseDuringQueueTest : BehaviorSpec({

    Given("a harvested scrape session with URLs waiting") {
        When("nobody intervenes") {
            val outcome = runScrapingQueue(startStatus = HARVESTED, queued = QUEUED_URLS, pauses = false)

            Then("every URL is scraped and the session completes") {
                outcome.scrapedUrls.size shouldBe QUEUED_URLS
                outcome.status shouldBe COMPLETED
                outcome.completedEvents shouldBe 1
            }
        }

        When("an admin pauses it while its first batch is being claimed") {
            val outcome = runScrapingQueue(startStatus = HARVESTED, queued = QUEUED_URLS, pauses = true)

            Then("it stays PAUSED: starting the batch never overwrites the pause with IN_PROGRESS") {
                outcome.status shouldBe PAUSED
                outcome.completedEvents shouldBe 0
            }

            Then("the batch is handed back unscraped, so a resume takes it up") {
                outcome.scrapedUrls.shouldBeEmpty()
                outcome.queueStatuses shouldBe setOf(PENDING)
            }
        }
    }

    Given("a scrape session in progress whose queue has just run dry") {
        When("an admin pauses it while the loop finds the queue empty") {
            val outcome = runScrapingQueue(startStatus = IN_PROGRESS, queued = 0, pauses = true)

            Then("it stays PAUSED, with no end date and no completion reported") {
                outcome.status shouldBe PAUSED
                outcome.ended shouldBe false
                outcome.completedEvents shouldBe 0
            }
        }

        When("nobody intervenes") {
            val outcome = runScrapingQueue(startStatus = IN_PROGRESS, queued = 0, pauses = false)

            Then("it completes, with an end date") {
                outcome.status shouldBe COMPLETED
                outcome.ended shouldBe true
                outcome.completedEvents shouldBe 1
            }
        }
    }

    Given("an API session in progress whose queue has just run dry") {
        When("an admin pauses it while the loop finds the queue empty") {
            val outcome = runEmptyApiQueue(pauses = true)

            Then("it stays PAUSED, with no end date and no completion reported") {
                outcome.status shouldBe PAUSED
                outcome.ended shouldBe false
                outcome.completedEvents shouldBe 0
            }
        }

        When("nobody intervenes") {
            val outcome = runEmptyApiQueue(pauses = false)

            Then("it completes, with an end date") {
                outcome.status shouldBe COMPLETED
                outcome.ended shouldBe true
                outcome.completedEvents shouldBe 1
            }
        }
    }
})
