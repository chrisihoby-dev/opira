package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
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
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.application.usecase.collection.scraping.startStatefulScraping
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private val runtimeObserver = object : ScrapingEngineObserver, ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private fun leases(granted: Boolean) = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = granted
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

private fun scrapingState(
    repo: FakeCollectionSessionRepository,
    recorder: SessionRuntimeRecorder,
    leaseGranted: Boolean = true,
): ScrapingStatePorts = object : ScrapingStatePorts {
    override val sessionRepository = repo
    override val queueRepository = repo
    override val leaseManager = leases(leaseGranted)
    override val runtimeRecorder = recorder
}

private fun apiState(
    repo: FakeCollectionSessionRepository,
    recorder: SessionRuntimeRecorder,
): ApiIntegrationStatePorts = object : ApiIntegrationStatePorts {
    override val sessionRepository = repo
    override val queueRepository = repo
    override val leaseManager = leases(granted = true)
    override val runtimeRecorder = recorder
}

private val scrapingExecution = object : ScrapingExecutionPorts {
    override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
    override val converter = ScopedUrlToScrapedItemConverter { scrape ->
        scrape { route -> CollectedBook(BookInfo.ScrapedBookInfo(id = route.url, title = "Book")) }
    }
    override val bookStorer = CollectedBookStorer { books ->
        StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size, bookProcessSuccessCount = books.size))
    }
    override val failureHandler = HarvestingFailureHandler { _, _ -> }
}

private val apiExecution = object : ApiIntegrationExecutionPorts {
    override val fetcher = ApiBooksPageFetcher { ApiFetchResult.Success(emptyList()) }
    override val storer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }
}

private fun searchTarget() = CollectionTarget.WebScrape.SearchSession(
    initiatedBy = "admin-123",
    searchQuery = "tremont",
    dataSource = DataSource.BOOKS_TO_SCRAPE,
    concurrency = 1,
    delayMs = 0L,
)

private fun apiTarget() = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
    initiatedBy = "admin-123",
    searchLabel = "intitle",
    searchValue = "kotlin",
    dataSource = DataSource.GOOGLE_BOOKS,
    concurrency = 1,
    delayMs = 0L,
)

private class RecordingRuntime : SessionRuntimeRecorder {
    val recorded = mutableListOf<String>()
    override suspend fun invoke(sessionId: String) {
        recorded += sessionId
    }
}

class SessionRuntimeRecordingTest : BehaviorSpec({

    Given("a scraping session started by a worker that wins the lease") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget()) as CollectionSession.WebScrape
        val runtime = RecordingRuntime()

        When("the engine starts it") {
            startStatefulScraping(
                session,
                statePorts = scrapingState(repo, runtime),
                executionPorts = scrapingExecution,
                engineObserver = runtimeObserver,
            )

            Then("where the worker runs is recorded once, for that session") {
                runtime.recorded shouldBe listOf(session.id)
            }
        }
    }

    Given("a scraping session whose lease is held by another worker") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget()) as CollectionSession.WebScrape
        val runtime = RecordingRuntime()

        When("the engine tries to start it") {
            startStatefulScraping(
                session,
                statePorts = scrapingState(repo, runtime, leaseGranted = false),
                executionPorts = scrapingExecution,
                engineObserver = runtimeObserver,
            )

            Then("nothing is recorded, because this worker does not run the session") {
                runtime.recorded shouldBe emptyList()
            }
        }
    }

    Given("a paused scraping session resumed on another worker") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget())
        repo.markHarvestingComplete(session.id, null)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
        val runtime = RecordingRuntime()

        When("the engine resumes it") {
            resumeStatefulScraping(
                session.id,
                statePorts = scrapingState(repo, runtime),
                executionPorts = scrapingExecution,
                engineObserver = runtimeObserver,
            )

            Then("the new location is recorded, because the session may now run elsewhere") {
                runtime.recorded shouldBe listOf(session.id)
            }
        }
    }

    Given("a recorder that fails while a resumed session still has work to do") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget())
        repo.markHarvestingComplete(session.id, null)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
        repo.insertQueuedItems(listOf(ScrapeUrl("item", session.id, "https://www.gutenberg.org/ebooks/item", "ean", PENDING, null)))
        val failing = SessionRuntimeRecorder { error("build lookup unavailable") }

        When("the engine resumes the session") {
            resumeStatefulScraping(
                session.id,
                statePorts = scrapingState(repo, failing),
                executionPorts = scrapingExecution,
                engineObserver = runtimeObserver,
            )

            Then("the failure is swallowed and the work still completes") {
                repo.queuedItems.getValue("item").status shouldBe COMPLETED
            }
        }
    }

    Given("an API collection session started and later resumed") {
        val repo = FakeCollectionSessionRepository()
        val started = repo.createSession(apiTarget()) as CollectionSession.ApiCollection
        val runtime = RecordingRuntime()

        When("the engine starts it") {
            startStatefulApiIntegration(
                started,
                statePorts = apiState(repo, runtime),
                executionPorts = apiExecution,
                engineObserver = runtimeObserver,
            )

            Then("API sessions record where they run as well") {
                runtime.recorded shouldBe listOf(started.id)
            }
        }

        When("the same session is paused and resumed") {
            repo.updateSessionStatus(started.id, CollectionSessionStatus.PAUSED)
            resumeStatefulApiIntegration(
                sessionId = started.id,
                statePorts = apiState(repo, runtime),
                executionPorts = apiExecution,
                engineObserver = runtimeObserver,
            )

            Then("the resume is recorded too") {
                runtime.recorded shouldBe listOf(started.id, started.id)
            }
        }
    }

    Given("state ports that do not track the runtime") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget()) as CollectionSession.WebScrape
        val untracked = object : ScrapingStatePorts {
            override val sessionRepository = repo
            override val queueRepository = repo
            override val leaseManager = leases(granted = true)
        }

        When("the engine starts a session") {
            startStatefulScraping(
                session,
                statePorts = untracked,
                executionPorts = scrapingExecution,
                engineObserver = runtimeObserver,
            )

            Then("the default no-op recorder keeps it working") {
                repo.getSession(session.id)?.status shouldBe CollectionSessionStatus.COMPLETED
            }
        }
    }
})
