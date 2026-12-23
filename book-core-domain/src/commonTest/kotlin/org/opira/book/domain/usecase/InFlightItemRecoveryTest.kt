package org.opira.book.domain.usecase

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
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
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.scraping.processScrapingQueue
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PROCESSING

private val NO_OP_OBSERVER = object : ScrapingEngineObserver, ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val ALWAYS_LEASED = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

private fun scrapingStatePorts(repo: FakeCollectionSessionRepository): ScrapingStatePorts = object : ScrapingStatePorts {
    override val sessionRepository = repo
    override val queueRepository = repo
    override val leaseManager = ALWAYS_LEASED
}

private fun scrapingExecutionPorts(
    converter: ScopedUrlToScrapedItemConverter,
    bookStorer: CollectedBookStorer = CollectedBookStorer { books ->
        StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size, bookProcessSuccessCount = books.size))
    },
): ScrapingExecutionPorts =
    object : ScrapingExecutionPorts {
        override val catalogHarvester = SearchCatalogHarvester { _, _ -> }
        override val converter = converter
        override val bookStorer = bookStorer
        override val failureHandler = HarvestingFailureHandler { _, _ -> }
    }

private fun collectedBook(url: String) = CollectedBook(BookInfo.ScrapedBookInfo(id = url, title = "Book"))

private fun searchTarget() = CollectionTarget.WebScrape.SearchSession(
    initiatedBy = "admin-123",
    searchQuery = "tremont",
    dataSource = DataSource.BOOKS_TO_SCRAPE,
    concurrency = 1,
    delayMs = 0L,
)

private fun scrapeUrl(id: String, sessionId: String, status: QueuedItemStatus) =
    ScrapeUrl(id, sessionId, "https://www.gutenberg.org/ebooks/$id", "ean-$id", status, null)

private fun FakeCollectionSessionRepository.statusOf(itemId: String): QueuedItemStatus =
    queuedItems.getValue(itemId).status

class InFlightItemRecoveryTest : BehaviorSpec({

    Given("a paused search session whose worker was stopped mid-batch, leaving items PROCESSING") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget())
        repo.markHarvestingComplete(session.id, null)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
        repo.insertQueuedItems(
            listOf(
                scrapeUrl("done", session.id, COMPLETED),
                scrapeUrl("stuck-1", session.id, PROCESSING),
                scrapeUrl("stuck-2", session.id, PROCESSING),
                scrapeUrl("waiting", session.id, PENDING),
            )
        )
        val scraped = mutableListOf<String>()
        val converter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { route ->
                scraped += route.url
                CollectedBook(BookInfo.ScrapedBookInfo(id = route.url, title = "Book"))
            }
        }

        When("the session is resumed") {
            resumeStatefulScraping(
                session.id,
                statePorts = scrapingStatePorts(repo),
                executionPorts = scrapingExecutionPorts(converter),
                engineObserver = NO_OP_OBSERVER,
            )

            Then("the in-flight items are scraped again instead of being skipped forever") {
                val scrapedIds = scraped.map { it.substringAfterLast("/") }
                scrapedIds shouldContainExactlyInAnyOrder listOf("stuck-1", "stuck-2", "waiting")
                repo.statusOf("stuck-1") shouldBe COMPLETED
                repo.statusOf("stuck-2") shouldBe COMPLETED
                repo.statusOf("waiting") shouldBe COMPLETED
            }

            Then("an item that already finished is not scraped a second time") {
                scraped.none { it.endsWith("/done") } shouldBe true
            }
        }
    }

    Given("an active search session whose batch is cancelled while a URL is being scraped") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget())
        repo.markHarvestingComplete(session.id, null)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.IN_PROGRESS)
        repo.insertQueuedItems(
            listOf(
                scrapeUrl("a", session.id, PENDING),
                scrapeUrl("b", session.id, PENDING),
                scrapeUrl("c", session.id, PENDING),
            )
        )
        val cancellingConverter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { throw CancellationException("session paused") }
        }

        When("the queue loop is running and the worker is cancelled") {
            val thrown = shouldThrow<CancellationException> {
                processScrapingQueue(
                    sessionId = session.id,
                    workerId = "worker",
                    statePorts = scrapingStatePorts(repo),
                    executionPorts = scrapingExecutionPorts(cancellingConverter),
                    engineObserver = NO_OP_OBSERVER,
                )
            }

            Then("cancellation propagates instead of being recorded as a failed URL") {
                thrown.message shouldBe "session paused"
                repo.queuedItems.values.none { it.status == QueuedItemStatus.FAILED } shouldBe true
            }

            Then("every claimed item is returned to PENDING, none is left PROCESSING") {
                repo.queuedItems.values.map { it.status }.toSet() shouldBe setOf(PENDING)
            }
        }
    }

    Given("an active search session whose batch stops after two of its three books were scraped, before any is stored") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(searchTarget())
        repo.markHarvestingComplete(session.id, null)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.IN_PROGRESS)
        repo.insertQueuedItems(listOf("a", "b", "c").map { scrapeUrl(it, session.id, PENDING) })
        val stored = mutableListOf<String>()
        val recordingStorer = CollectedBookStorer { books ->
            stored += books.filterIsInstance<CollectedBook>().map { it.bookInfo.id.substringAfterLast("/") }
            StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size, bookProcessSuccessCount = books.size))
        }
        var statusesWhileScrapingThird = emptyMap<String, QueuedItemStatus>()
        val stoppingConverter = ScopedUrlToScrapedItemConverter { scrape ->
            scrape { route ->
                if (route.url.endsWith("/c")) {
                    statusesWhileScrapingThird = listOf("a", "b").associateWith { repo.statusOf(it) }
                    throw CancellationException("session paused")
                }
                collectedBook(route.url)
            }
        }
        val workingConverter = ScopedUrlToScrapedItemConverter { scrape -> scrape { route -> collectedBook(route.url) } }

        When("the worker is stopped while scraping the third, and the session is then resumed") {
            shouldThrow<CancellationException> {
                processScrapingQueue(
                    sessionId = session.id,
                    workerId = "worker",
                    statePorts = scrapingStatePorts(repo),
                    executionPorts = scrapingExecutionPorts(stoppingConverter, recordingStorer),
                    engineObserver = NO_OP_OBSERVER,
                )
            }
            val storedBeforeResume = stored.toList()
            val statusesAfterStop = repo.queuedItems.values.map { it.status }.toSet()
            repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
            resumeStatefulScraping(
                session.id,
                statePorts = scrapingStatePorts(repo),
                executionPorts = scrapingExecutionPorts(workingConverter, recordingStorer),
                engineObserver = NO_OP_OBSERVER,
            )

            Then("the two scraped books are not marked done before they are stored, so a crash then loses neither") {
                statusesWhileScrapingThird shouldBe mapOf("a" to PROCESSING, "b" to PROCESSING)
            }

            Then("the stop stores nothing and hands all three back to the queue") {
                storedBeforeResume shouldBe emptyList()
                statusesAfterStop shouldBe setOf(PENDING)
            }

            Then("the resumed session stores every book of the batch") {
                stored shouldContainExactlyInAnyOrder listOf("a", "b", "c")
                repo.queuedItems.values.map { it.status }.toSet() shouldBe setOf(COMPLETED)
            }
        }
    }

    Given("a paused API session whose fetch was interrupted, leaving a page PROCESSING") {
        val repo = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L,
        )
        val session = repo.createSession(target)
        repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
        repo.insertQueuedItems(listOf<CollectionQueueItem>(ApiPage("page-0", session.id, 0, PROCESSING, null)))
        var fetchCount = 0
        val pageFetcher = ApiBooksPageFetcher {
            fetchCount++
            ApiFetchResult.Success(emptyList())
        }
        val statePorts = object : ApiIntegrationStatePorts {
            override val sessionRepository = repo
            override val queueRepository = repo
            override val leaseManager = ALWAYS_LEASED
        }
        val executionPorts = object : ApiIntegrationExecutionPorts {
            override val fetcher = pageFetcher
            override val storer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }
        }

        When("the API session is resumed") {
            resumeStatefulApiIntegration(
                sessionId = session.id,
                statePorts = statePorts,
                executionPorts = executionPorts,
                engineObserver = NO_OP_OBSERVER,
            )

            Then("the interrupted page is fetched again and completes") {
                fetchCount shouldBe 1
                repo.statusOf("page-0") shouldBe COMPLETED
            }
        }
    }
})
