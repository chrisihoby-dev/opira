package org.opira.book.domain.usecase

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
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
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.RouteInfos

private const val LAST_PAGE = 2

private val SILENT = object : ScrapingEngineObserver, ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val LEASES = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

/** A store whose next answers can be replaced: [beforeStoring] runs first and may answer or throw in its place. */
private class FakeStore(var beforeStoring: () -> StoreOutcome? = { null }) {
    val stored = mutableListOf<String>()

    val port = CollectedBookStorer { items: List<CollectedBookInfos> ->
        beforeStoring() ?: run {
            stored += items.filterIsInstance<CollectedBook>().map { it.bookInfo.id }
            StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = items.size, bookProcessSuccessCount = items.size))
        }
    }
}

private val DOWN = StoreOutcome.NotStored("the store is down.")

/** An API session of [LAST_PAGE] + 1 pages, one book each, fetched one page at a time. */
private class ApiRun(val store: FakeStore, wrapQueue: (CollectionQueueRepository) -> CollectionQueueRepository = { it }) {
    private val repo = FakeCollectionSessionRepository()
    private val state = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = wrapQueue(repo)
        override val leaseManager = LEASES
    }
    private val execution = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher { query ->
            val book = BookInfo.ApiBookInfo(
                id = "p${query.pageIndex}", isbn = "", title = "t", cover = "", category = "", detailUrl = "", description = "",
            )
            ApiFetchResult.Success(listOf(CollectedBook(book)), isLastPage = query.pageIndex == LAST_PAGE)
        }
        override val storer = store.port
    }
    private lateinit var id: String

    suspend fun start() {
        val session = repo.createSession(
            CollectionTarget.ApiCollection.SimpleIndexedQuery(
                initiatedBy = "admin", query = "q", dataSource = DataSource.GUTENBERG, concurrency = 1, delayMs = 0L,
            ),
        ) as CollectionSession.ApiCollection
        id = session.id
        startStatefulApiIntegration(session, statePorts = state, executionPorts = execution, engineObserver = SILENT)
    }

    /** What the recovery of an abandoned session does: pause it, so that it can be resumed. */
    suspend fun recoverAndResume() {
        repo.updateSessionStatus(id, PAUSED)
        resume()
    }

    suspend fun resume() =
        resumeStatefulApiIntegration(id, statePorts = state, executionPorts = execution, engineObserver = SILENT)

    fun session() = repo.sessions.getValue(id)
    fun queue() = repo.queuedItems.values.map { it.id.substringAfterLast('_') to it.status }
}

class UnsavedBatchTest : BehaviorSpec({

    Given("a scraping session of two books and a page that fails, and a store that is down") {
        val repo = FakeCollectionSessionRepository()
        val store = FakeStore { DOWN }
        val id = repo.createSession(
            CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin", searchQuery = "q", dataSource = DataSource.BOOKS_TO_SCRAPE, concurrency = 1, delayMs = 0L,
            ),
        ).id
        repo.markHarvestingComplete(id, null)
        repo.updateSessionStatus(id, PAUSED)
        repo.insertQueuedItems(listOf("a", "b", "broken").map { ScrapeUrl(it, id, it, null, QueuedItemStatus.PENDING, null) })
        var broken = true
        val state = object : ScrapingStatePorts {
            override val sessionRepository = repo
            override val queueRepository = repo
            override val leaseManager = LEASES
        }
        val execution = object : ScrapingExecutionPorts {
            override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
            override val converter = ScopedUrlToScrapedItemConverter { scrape ->
                scrape { route ->
                    val url = (route as RouteInfos.UrlInfosRoute).url
                    if (url == "broken" && broken) BookPageError("bad page", url) else CollectedBook(BookInfo.ScrapedBookInfo(id = url, title = "t"))
                }
            }
            override val bookStorer = store.port
            override val failureHandler = HarvestingFailureHandler { _, error -> throw error }
        }
        suspend fun resume() = resumeStatefulScraping(id, statePorts = state, executionPorts = execution, engineObserver = SILENT)

        When("the batch cannot be stored") {
            resume()
            val paused = repo.sessions.getValue(id)
            val items = repo.queuedItems.values.map { it.status }

            Then("the session pauses, saying how many books were not saved and why") {
                paused.status shouldBe PAUSED
                paused.pauseReason shouldBe "2 collected books could not be saved: the store is down. Resume the session to collect them again."
            }

            Then("every URL is back in the queue and nothing is counted") {
                items.toSet() shouldBe setOf(QueuedItemStatus.PENDING)
                (paused.totalScraped + paused.totalSuccess + paused.externalErrors) shouldBe 0
            }
        }

        When("the store is back and the session is resumed") {
            store.beforeStoring = { null }
            broken = false
            resume()

            Then("every book is stored once and counted once") {
                store.stored shouldContainExactlyInAnyOrder listOf("a", "b", "broken")
                repo.sessions.getValue(id).status shouldBe COMPLETED
                repo.sessions.getValue(id).totalScraped shouldBe 3
            }
        }
    }

    Given("an API session whose store is down when the first page is saved") {
        val store = FakeStore { DOWN }
        val run = ApiRun(store)

        When("the session starts") {
            run.start()
            val paused = run.session()
            val queue = run.queue()

            Then("it pauses with the reason instead of going on without the page") {
                paused.status shouldBe PAUSED
                paused.pauseReason shouldBe "1 collected book could not be saved: the store is down. Resume the session to collect them again."
                store.stored.shouldBeEmpty()
            }

            Then("the page is back in the queue, with no page after it, and nothing is counted") {
                queue shouldContainExactly listOf("0" to QueuedItemStatus.PENDING)
                (paused.totalHarvested + paused.externalErrors) shouldBe 0
            }
        }

        When("the store is back and the session is resumed") {
            store.beforeStoring = { null }
            run.resume()

            Then("no page is missing") {
                store.stored shouldContainExactly listOf("p0", "p1", "p2")
                run.session().status shouldBe COMPLETED
                run.session().totalSuccess shouldBe 3
            }

            Then("the finished session no longer asks to be resumed") {
                run.session().pauseReason shouldBe null
            }
        }
    }

    Given("an API session whose worker is stopped while the first page is being saved") {
        val store = FakeStore { throw CancellationException("worker stopped") }
        val run = ApiRun(store)

        When("the session is recovered and resumed") {
            shouldThrow<CancellationException> { run.start() }
            store.beforeStoring = { null }
            run.recoverAndResume()

            Then("the page is fetched again and stored") {
                store.stored shouldContainExactly listOf("p0", "p1", "p2")
                run.session().status shouldBe COMPLETED
            }
        }
    }

    Given("an API session whose worker is stopped after a page was saved, before the next one is queued") {
        val store = FakeStore()
        var inserts = 0
        val run = ApiRun(store) { queue ->
            object : CollectionQueueRepository by queue {
                override suspend fun insertQueuedItems(items: List<CollectionQueueItem>) {
                    // The first insert is the start of the session, the second one queues the page after page 0.
                    if (++inserts == 2) throw CancellationException("worker stopped")
                    queue.insertQueuedItems(items)
                }
            }
        }

        When("the session is recovered and resumed") {
            shouldThrow<CancellationException> { run.start() }
            run.recoverAndResume()

            Then("the session does not end there: the pages after it are collected too") {
                store.stored.distinct() shouldContainExactly listOf("p0", "p1", "p2")
                run.session().status shouldBe COMPLETED
            }
        }
    }
})
