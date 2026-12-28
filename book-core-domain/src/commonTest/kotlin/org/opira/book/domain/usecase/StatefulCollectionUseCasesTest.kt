package org.opira.book.domain.usecase

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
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
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseManager
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionQueueRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.application.usecase.collection.scraping.processScrapingQueue
import org.opira.book.application.usecase.collection.scraping.resumeStatefulScraping
import org.opira.book.application.usecase.collection.scraping.startStatefulScraping
import org.opira.book.application.usecase.collection.session.getCollectionSession
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection.LabelValueIndexedQuery
import org.opira.book.domain.model.book.scraped.CollectionSession.ApiCollection.SimpleIndexedQuery
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape.SearchSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.RouteInfos.BookInfosRoute
import org.opira.book.domain.model.book.scraped.RouteInfos.UrlInfosRoute
import org.opira.book.domain.model.book.scraped.canPause
import org.opira.book.domain.model.book.scraped.canResume
import org.opira.book.domain.model.book.scraped.toPauseMessage
import kotlin.time.Clock.System.now
import kotlin.time.Instant

private fun createStatePorts(
    sessionRepo: CollectionSessionRepository,
    leaseMgr: ActiveSessionLeaseManager
): ScrapingStatePorts = object : ScrapingStatePorts {
    override val sessionRepository = sessionRepo
    override val queueRepository =
        sessionRepo as CollectionQueueRepository
    override val leaseManager = leaseMgr
}

private fun createExecutionPorts(
    harvester: SearchCatalogHarvester,
    converter: ScopedUrlToScrapedItemConverter,
    storer: CollectedBookStorer,
    failureHndlr: HarvestingFailureHandler
): ScrapingExecutionPorts = object : ScrapingExecutionPorts {
    override val catalogHarvester = harvester
    override val converter = converter
    override val bookStorer = storer
    override val failureHandler = failureHndlr
}

class StatefulCollectionUseCasesTest : BehaviorSpec({

    fun createDefaultFailureHandler(sessionRepository: CollectionSessionRepository) =
        HarvestingFailureHandler { sessionId, error ->
            val pauseMessage = error.toPauseMessage("Harvesting interrupted by error. Error")
            sessionRepository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseMessage)
        }

    val mockScrapingObserver = object : ScrapingEngineObserver, ApiIntegrationEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {}
        override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
        override suspend fun onBatchScraped(
            sessionId: String,
            successCount: Int,
            failureCount: Int,
            externalErrors: Int
        ) {
        }

        override suspend fun onSessionCompleted(sessionId: String) {}
        override suspend fun onSessionFailed(sessionId: String, error: String) {}
        override suspend fun onSessionPaused(sessionId: String) {}
    }

    val scrapingEngineObserver: ScrapingEngineObserver = mockScrapingObserver
    val apiIntegrationEngineObserver: ApiIntegrationEngineObserver = mockScrapingObserver

    val leaseRepository = object : ActiveSessionLeaseRepository {
        override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
        override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
        override suspend fun releaseLease(sessionId: String, workerId: String) {}
        override suspend fun revokeLease(sessionId: String) {}
    }

    val dummyUrlHarvester =
        SearchCatalogHarvester { _, _ -> }
    val dummyFailureHandler =
        HarvestingFailureHandler { _, _ -> }

    val mockScopedConverter = ScopedUrlToScrapedItemConverter { scrapItemsInfoFn ->
        scrapItemsInfoFn { route ->
            when (route) {
                is BookInfosRoute -> {
                    when (route.ean) {
                        "error-ean" -> BookPageError("Failed to scrape EAN", route.url)
                        "process-error-ean" -> CollectionProcessError("Process error EAN")
                        else -> CollectedBook(
                            BookInfo.ScrapedBookInfo(
                                title = "Book Title for ${route.ean}",
                                price = "12.99",
                                cover = "http://example.com/cover.jpg",
                                category = "Fiction",
                                detailUrl = route.url,
                                description = "Desc",
                                isbn = route.ean,
                                id = route.ean
                            )
                        )
                    }
                }

                is UrlInfosRoute -> {
                    if (route.url.contains("error")) {
                        BookPageError("Failed to scrape URL", route.url)
                    } else {
                        CollectedBook(
                            BookInfo.ScrapedBookInfo(
                                title = "Book Title for URL",
                                price = "12.99",
                                cover = "http://example.com/cover.jpg",
                                category = "Fiction",
                                detailUrl = route.url,
                                description = "Desc",
                                isbn = "123456789",
                                id = "123456789"
                            )
                        )
                    }
                }
            }
        }
    }

    Given("A successful scraping flow") {
        val sessionRepository = FakeCollectionSessionRepository()
        val defaultFailureHandler = createDefaultFailureHandler(sessionRepository)
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urlHarvester = SearchCatalogHarvester { _, urlHandler ->
            urlHandler(
                listOf(
                    BookInfosRoute("ean-1", "http://root.url/1"),
                    BookInfosRoute("ean-2", "http://root.url/2")
                )
            )
        }
        val collectedBookStorer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size,
                bookProcessFailureCount = 0,
                externalErrorsCount = 0
            ))
        }

        When("startStatefulScraping is called") {
            startStatefulScraping(
                session,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    defaultFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("session completes successfully with counts updated") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.COMPLETED
                finalSession.totalHarvested shouldBe 2
                finalSession.totalScraped shouldBe 2
                finalSession.totalSuccess shouldBe 2
                finalSession.endedAt shouldNotBe null
            }
        }
    }

    Given("A session that gets paused during harvesting") {
        val sessionRepository = FakeCollectionSessionRepository()
        val defaultFailureHandler = createDefaultFailureHandler(sessionRepository)
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urlHarvester = SearchCatalogHarvester { _, urlHandler ->
            pauseStatefulScraping(
                sessionId = session.id,
                sessions = sessionRepository,
                pauser = sessionRepository,
                pausedObserver = scrapingEngineObserver
            )
            urlHandler(listOf(BookInfosRoute("ean-1", "http://root.url/1")))
        }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("startStatefulScraping is executed") {
            startStatefulScraping(
                session,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    defaultFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("session remains PAUSED despite harvester finishing (uninterruptible harvesting)") {
                val finalSession = sessionRepository.getSession(session.id)!!
                // Note: The harvester quietly finishes in the background, but leaves the state PAUSED
                // so the queue processing doesn't automatically resume.
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.isHarvestingComplete shouldBe true
            }
        }
    }

    Given("An url harvester that throws an exception") {
        val sessionRepository = FakeCollectionSessionRepository()
        val defaultFailureHandler = createDefaultFailureHandler(sessionRepository)
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urlHarvester = SearchCatalogHarvester { _, _ ->
            error("Network down")
        }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("startStatefulScraping is executed") {
            startStatefulScraping(
                session,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    defaultFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("session is marked as PAUSED with pauseReason, preserving partial URLs") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.pauseReason shouldNotBe null
                finalSession.isHarvestingComplete shouldBe false
            }
        }
    }

    Given("A scraping flow interrupted by cancellation") {
        val sessionRepository = FakeCollectionSessionRepository()
        val defaultFailureHandler = createDefaultFailureHandler(sessionRepository)
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urlHarvester = SearchCatalogHarvester { _, _ ->
            throw CancellationException("Cancelled by user scope")
        }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("startStatefulScraping is executed") {
            val exception = shouldThrow<CancellationException> {
                startStatefulScraping(
                    session,
                    statePorts = createStatePorts(sessionRepository, leaseRepository),
                    executionPorts = createExecutionPorts(
                        urlHarvester,
                        mockScopedConverter,
                        collectedBookStorer,
                        defaultFailureHandler
                    ),
                    engineObserver = scrapingEngineObserver
                )
            }

            Then("CancellationException is rethrown and session status is still HARVESTING") {
                exception.message shouldBe "Cancelled by user scope"
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.HARVESTING
            }
        }
    }

    Given("A scraping session whose start is cancelled while it harvests") {
        val sessionRepository = FakeCollectionSessionRepository()
        val session = sessionRepository.createSession(
            CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin-123",
                searchQuery = "kotlin",
                dataSource = DataSource.BOOKS_TO_SCRAPE
            )
        ) as SearchSession
        val leases = ReleaseRecordingLeases()
        val urlHarvester = SearchCatalogHarvester { _, _ -> throw CancellationException("Cancelled by user scope") }

        When("startStatefulScraping is executed") {
            shouldThrow<CancellationException> {
                startStatefulScraping(
                    session,
                    statePorts = createStatePorts(sessionRepository, leases),
                    executionPorts = createExecutionPorts(
                        urlHarvester,
                        mockScopedConverter,
                        CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) },
                        createDefaultFailureHandler(sessionRepository)
                    ),
                    engineObserver = scrapingEngineObserver
                )
            }

            Then("its lease is released before the cancellation goes on, so another pod can take the session") {
                leases.released shouldBe listOf(session.id)
            }
        }
    }

    Given("An API session whose start is cancelled while it fetches a page") {
        val sessionRepository = FakeCollectionSessionRepository()
        val session = sessionRepository.createSession(
            CollectionTarget.ApiCollection.LabelValueIndexedQuery(
                initiatedBy = "admin-123",
                searchLabel = "intitle",
                searchValue = "kotlin",
                dataSource = DataSource.GOOGLE_BOOKS,
                concurrency = 1,
                delayMs = 0L
            )
        ) as LabelValueIndexedQuery
        val leases = ReleaseRecordingLeases()
        val apiBooksPageFetcher = ApiBooksPageFetcher { _ -> throw CancellationException("Cancelled by user scope") }

        When("startStatefulApiIntegration is executed") {
            shouldThrow<CancellationException> {
                startStatefulApiIntegration(
                    session,
                    statePorts = createApiStatePorts(sessionRepository, leases),
                    executionPorts = createApiExecutionPorts(apiBooksPageFetcher, CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }),
                    engineObserver = apiIntegrationEngineObserver
                )
            }

            Then("its lease is released before the cancellation goes on, so another pod can take the session") {
                leases.released shouldBe listOf(session.id)
            }
        }
    }

    Given("A url harvester that throws an exception after harvesting some books, with a failure handler that finishes the harvest") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession

        val finishingFailureHandler = HarvestingFailureHandler { sessionId, error ->
            val errorMessage = error.toPauseMessage("Harvesting interrupted")
            sessionRepository.markHarvestingComplete(sessionId, errorMessage)
            sessionRepository.updateSessionStatus(sessionId, CollectionSessionStatus.IN_PROGRESS)
        }

        val urlHarvester = SearchCatalogHarvester { _, urlHandler ->
            urlHandler(listOf(BookInfosRoute("ean-1", "http://root.url/1")))
            error("Connection lost mid-way")
        }

        val collectedBookStorer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size,
                bookProcessFailureCount = 0,
                externalErrorsCount = 0
            ))
        }

        When("startStatefulScraping is executed") {
            startStatefulScraping(
                session,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    finishingFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("session is marked as PARTIALLY_COMPLETED, and the harvested book is successfully scraped") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PARTIALLY_COMPLETED
                finalSession.harvestError shouldBe "Harvesting interrupted: Connection lost mid-way"
                finalSession.isHarvestingComplete shouldBe true
                finalSession.totalHarvested shouldBe 1
                finalSession.totalSuccess shouldBe 1
            }
        }
    }

    Given("A session that is not in progress") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("processScrapingQueue is called directly") {
            processScrapingQueue(
                session.id,
                workerId = "worker",
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    dummyUrlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    dummyFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("it returns immediately and leaves status unchanged since PENDING is not an active status") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PENDING
            }
        }
    }

    Given("A session encountering external errors during integration") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urls = listOf(
            ScrapeUrl("1", session.id, "http://url/1", null, QueuedItemStatus.PENDING, null)
        )
        sessionRepository.insertQueuedItems(urls)
        sessionRepository.markHarvestingComplete(session.id)
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.HARVESTED)

        val collectedBookStorer = CollectedBookStorer {
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = 1,
                bookProcessSuccessCount = 0,
                bookProcessFailureCount = 0,
                externalErrorsCount = 1
            ))
        }

        When("processScrapingQueue runs") {
            processScrapingQueue(
                session.id,
                workerId = "worker",
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    dummyUrlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    dummyFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("the session transitions to PAUSED due to external errors") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.totalScraped shouldBe 1
                finalSession.externalErrors shouldBe 1
            }
        }
    }

    Given("A session containing URLs that fail scraping") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urls = listOf(
            ScrapeUrl("1", session.id, "http://url/1", "error-ean", QueuedItemStatus.PENDING, null),
            ScrapeUrl("2", session.id, "http://url/2", "process-error-ean", QueuedItemStatus.PENDING, null)
        )
        sessionRepository.insertQueuedItems(urls)
        sessionRepository.markHarvestingComplete(session.id)
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.HARVESTED)

        val collectedBookStorer = CollectedBookStorer {
            StoreOutcome.Stored(ProcessReportModel())
        }

        When("processScrapingQueue runs") {
            processScrapingQueue(
                session.id,
                workerId = "worker",
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    dummyUrlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    dummyFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("URLs are marked as FAILED with their respective error messages") {
                val queuedUrl1 = sessionRepository.queuedItems.getValue("1")
                queuedUrl1.status shouldBe QueuedItemStatus.FAILED
                queuedUrl1.errorMessage shouldBe "Failed to scrape EAN"

                val queuedUrl2 = sessionRepository.queuedItems.getValue("2")
                queuedUrl2.status shouldBe QueuedItemStatus.FAILED
                queuedUrl2.errorMessage shouldBe "Process error EAN"

                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.COMPLETED
            }
        }
    }

    Given("A repository that throws an exception during count updates") {
        val sessionRepository = object : FakeCollectionSessionRepository() {
            override suspend fun incrementSessionCountsRaw(
                sessionId: String,
                harvestedDelta: Int,
                scrapedDelta: Int,
                successDelta: Int,
                failureDelta: Int,
                externalErrorsDelta: Int
            ) {
                error("Database error")
            }
        }
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urls = listOf(
            ScrapeUrl("1", session.id, "http://url/1", null, QueuedItemStatus.PENDING, null)
        )
        sessionRepository.insertQueuedItems(urls)
        sessionRepository.markHarvestingComplete(session.id)
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.HARVESTED)

        val collectedBookStorer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size,
                bookProcessFailureCount = 0,
                externalErrorsCount = 0
            ))
        }

        When("processScrapingQueue is executed") {
            processScrapingQueue(
                session.id,
                workerId = "worker",
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    dummyUrlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    dummyFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )

            Then("the exception is caught, pending URLs are reset to PENDING, and session status is PAUSED") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                sessionRepository.queuedItems.getValue("1").status shouldBe QueuedItemStatus.PENDING
            }
        }
    }

    Given("A session to pause and resume") {
        val sessionRepository = FakeCollectionSessionRepository()
        val urlHarvester = SearchCatalogHarvester { _, _ -> }
        val defaultFailureHandler = HarvestingFailureHandler { _, _ -> }
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target) as SearchSession
        val urls = listOf(
            ScrapeUrl("1", session.id, "http://url/1", null, QueuedItemStatus.PENDING, null)
        )
        sessionRepository.insertQueuedItems(urls)
        sessionRepository.markHarvestingComplete(session.id)
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)

        val collectedBookStorer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size
            ))
        }

        When("pauseStatefulScraping is called") {
            pauseStatefulScraping(
                sessionId = session.id,
                sessions = sessionRepository,
                pauser = sessionRepository,
                pausedObserver = scrapingEngineObserver
            )
            Then("status is set to PAUSED") {
                sessionRepository.getSession(session.id)!!.status shouldBe CollectionSessionStatus.PAUSED
            }
        }

        When("resumeStatefulScraping is called on a paused session") {
            resumeStatefulScraping(
                session.id,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    defaultFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )
            Then("the session resumes and processes queue to completion") {
                sessionRepository.getSession(session.id)!!.status shouldBe CollectionSessionStatus.COMPLETED
            }
        }

        When("resumeStatefulScraping is called on a paused Gutenberg session where harvesting is not complete") {
            val targetGutenberg = CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin-123",
                searchQuery = "kotlin",
                dataSource = DataSource.BOOKS_TO_SCRAPE
            )
            val incompleteSession = sessionRepository.createSession(targetGutenberg) as SearchSession

            // Set some harvested count so we check offset
            sessionRepository.incrementSessionCounts(incompleteSession.id, harvestedDelta = 50)
            sessionRepository.updateSessionStatus(incompleteSession.id, CollectionSessionStatus.PAUSED)

            var observedStartIndex = -1
            val gutenbergHarvester = SearchCatalogHarvester { target, urlHandler ->
                observedStartIndex = target.totalHarvested + 1
                urlHandler(listOf(BookInfosRoute("ean-3", "http://root.url/3")))
            }
            val failureHandler = HarvestingFailureHandler { _, _ -> }

            val job = CoroutineScope(Dispatchers.Default).launch {
                resumeStatefulScraping(
                    incompleteSession.id,
                    statePorts = createStatePorts(sessionRepository, leaseRepository),
                    executionPorts = createExecutionPorts(
                        gutenbergHarvester,
                        mockScopedConverter,
                        collectedBookStorer,
                        failureHandler
                    ),
                    engineObserver = scrapingEngineObserver
                )
            }

            Then("the session resumes with the correct page offset and completes as COMPLETED") {
                job.join()
                observedStartIndex shouldBe 51
                sessionRepository.getSession(incompleteSession.id)!!.status shouldBe CollectionSessionStatus.COMPLETED
            }
        }

        When("resumeStatefulScraping is called on a non-paused session") {
            val completedSession = sessionRepository.createSession(target)
            sessionRepository.updateSessionStatus(completedSession.id, CollectionSessionStatus.COMPLETED)

            resumeStatefulScraping(
                completedSession.id,
                statePorts = createStatePorts(sessionRepository, leaseRepository),
                executionPorts = createExecutionPorts(
                    urlHarvester,
                    mockScopedConverter,
                    collectedBookStorer,
                    defaultFailureHandler
                ),
                engineObserver = scrapingEngineObserver
            )
            Then("it does not process queue and status remains COMPLETED") {
                sessionRepository.getSession(completedSession.id)!!.status shouldBe CollectionSessionStatus.COMPLETED
            }
        }
    }

    Given("CollectionSession control states evaluation (canPause and canResume)") {
        val sessionRepository = FakeCollectionSessionRepository()

        When("evaluating a search session after harvesting is complete") {
            val target = CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin-123",
                searchQuery = "kotlin",
                dataSource = DataSource.BOOKS_TO_SCRAPE
            )
            val session = sessionRepository.createSession(target) as SearchSession
            sessionRepository.markHarvestingComplete(session.id)
            sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.IN_PROGRESS)
            val updated = sessionRepository.getSession(session.id)!!

            Then("canPause is true and canResume is false") {
                updated.canPause shouldBe true
                updated.canResume shouldBe false
            }
        }

        When("evaluating a Gutenberg session during harvesting") {
            val target = CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin-123",
                searchQuery = "kotlin",
                dataSource = DataSource.BOOKS_TO_SCRAPE
            )
            val session = sessionRepository.createSession(target) as SearchSession
            sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.HARVESTING)
            val updated = sessionRepository.getSession(session.id)!!

            Then("canPause is true and canResume is false") {
                updated.canPause shouldBe true
                updated.canResume shouldBe false
            }
        }

        When("evaluating a paused session") {
            val target = CollectionTarget.WebScrape.SearchSession(
                initiatedBy = "admin-123",
                searchQuery = "kotlin",
                dataSource = DataSource.BOOKS_TO_SCRAPE
            )
            val session = sessionRepository.createSession(target) as SearchSession
            sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
            val updated = sessionRepository.getSession(session.id)!!

            Then("canPause is false and canResume is true") {
                updated.canPause shouldBe false
                updated.canResume shouldBe true
            }
        }
    }

    Given("A successful API Integration flow") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 2,
            delayMs = 0L
        )
        val session = sessionRepository.createSession(target) as LabelValueIndexedQuery

        val apiBooksPageFetcher = ApiBooksPageFetcher { query ->
            if (query.pageIndex < 2) {
                ApiFetchResult.Success(
                    books = listOf(
                        CollectedBook(
                            BookInfo.ScrapedBookInfo(
                                id = "api-${query.pageIndex}",
                                isbn = "api-${query.pageIndex}",
                                title = "Kotlin",
                                price = "10.00",
                                cover = "",
                                category = "",
                                detailUrl = "",
                                description = ""
                            )
                        )
                    )
                )
            } else {
                ApiFetchResult.Success(books = emptyList())
            }
        }

        val collectedBookStorer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size,
                bookProcessFailureCount = 0,
                externalErrorsCount = 0
            ))
        }

        When("startStatefulApiIntegration is called") {
            startStatefulApiIntegration(
                session,
                statePorts = createApiStatePorts(sessionRepository),
                executionPorts = createApiExecutionPorts(apiBooksPageFetcher, collectedBookStorer),
                engineObserver = apiIntegrationEngineObserver
            )

            Then("session completes successfully with counts updated") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.COMPLETED
                finalSession.totalHarvested shouldBe 2 // 2 pages returned 1 book each
                finalSession.totalScraped shouldBe 2
                finalSession.totalSuccess shouldBe 2
                finalSession.endedAt shouldNotBe null
            }
        }
    }

    Given("An API Integration flow encountering a fatal error") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L
        )
        val session = sessionRepository.createSession(target) as LabelValueIndexedQuery

        val apiBooksPageFetcher = ApiBooksPageFetcher { _ ->
            ApiFetchResult.FatalError.RateLimitExceeded("Rate limit exceeded")
        }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("startStatefulApiIntegration is called") {
            startStatefulApiIntegration(
                session,
                statePorts = createApiStatePorts(sessionRepository),
                executionPorts = createApiExecutionPorts(apiBooksPageFetcher, collectedBookStorer),
                engineObserver = apiIntegrationEngineObserver
            )

            Then("session pauses due to external errors") {
                val finalSession = sessionRepository.getSession(session.id)!!
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.externalErrors shouldBe 1
                finalSession.pauseReason shouldNotBe null
            }
        }
    }

    Given("An API Integration flow encountering lease contention on start") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L
        )
        val session = sessionRepository.createSession(target) as LabelValueIndexedQuery

        val contendingLeaseRepo = object : ActiveSessionLeaseRepository {
            override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean =
                false

            override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = false
            override suspend fun releaseLease(sessionId: String, workerId: String) {}
            override suspend fun revokeLease(sessionId: String) {}
        }

        val apiBooksPageFetcher = ApiBooksPageFetcher { _ -> ApiFetchResult.Success(emptyList()) }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("startStatefulApiIntegration is called but lease acquisition fails") {
            startStatefulApiIntegration(
                session,
                statePorts = createApiStatePorts(sessionRepository, contendingLeaseRepo),
                executionPorts = createApiExecutionPorts(apiBooksPageFetcher, collectedBookStorer),
                engineObserver = apiIntegrationEngineObserver
            )

            Then("session remains PENDING and does not start") {
                val currentSession = sessionRepository.getSession(session.id)!!
                currentSession.status shouldBe CollectionSessionStatus.PENDING
            }
        }
    }

    Given("An API Integration flow resuming with distributed lease") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L
        )
        val session = sessionRepository.createSession(target) as LabelValueIndexedQuery
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)

        var leaseAcquired = false
        var leaseReleased = false

        val trackingLeaseRepo = object : ActiveSessionLeaseRepository {
            override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean {
                leaseAcquired = true
                return true
            }

            override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
            override suspend fun releaseLease(sessionId: String, workerId: String) {
                leaseReleased = true
            }

            override suspend fun revokeLease(sessionId: String) {}
        }

        val apiBooksPageFetcher = ApiBooksPageFetcher { _ -> ApiFetchResult.Success(emptyList()) }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("resumeStatefulApiIntegration is called") {
            resumeStatefulApiIntegration(
                sessionId = session.id,
                statePorts = createApiStatePorts(sessionRepository, trackingLeaseRepo),
                executionPorts = createApiExecutionPorts(apiBooksPageFetcher, collectedBookStorer),
                engineObserver = apiIntegrationEngineObserver
            )

            Then("it acquires lease, processes queue, and releases lease on completion") {
                leaseAcquired shouldBe true
                leaseReleased shouldBe true
            }
        }
    }

    Given("An API Integration flow resuming when lease acquisition fails") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L
        )
        val session = sessionRepository.createSession(target) as LabelValueIndexedQuery
        sessionRepository.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)

        val contendingLeaseRepo = object : ActiveSessionLeaseRepository {
            override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean =
                false

            override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = false
            override suspend fun releaseLease(sessionId: String, workerId: String) {}
            override suspend fun revokeLease(sessionId: String) {}
        }

        val apiBooksPageFetcher = ApiBooksPageFetcher { _ -> ApiFetchResult.Success(emptyList()) }
        val collectedBookStorer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }

        When("resumeStatefulApiIntegration is called but lease is unavailable") {
            // Virtual time: the resume waits for the lease before it gives up.
            runTest {
                resumeStatefulApiIntegration(
                    sessionId = session.id,
                    statePorts = createApiStatePorts(sessionRepository, contendingLeaseRepo),
                    executionPorts = createApiExecutionPorts(apiBooksPageFetcher, collectedBookStorer),
                    engineObserver = apiIntegrationEngineObserver
                )
            }

            Then("it remains PAUSED and does not process") {
                val currentSession = sessionRepository.getSession(session.id)!!
                currentSession.status shouldBe CollectionSessionStatus.PAUSED
            }
        }
    }

    Given("getScrapingSession lookup") {
        val sessionRepository = FakeCollectionSessionRepository()
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "kotlin",
            dataSource = DataSource.BOOKS_TO_SCRAPE
        )
        val session = sessionRepository.createSession(target)

        When("getScrapingSession is called with valid id") {
            val retrieved = getCollectionSession(
                sessionId = session.id,
                sessions = sessionRepository
            )
            Then("it returns the session") {
                retrieved shouldNotBe null
                retrieved!!.id shouldBe session.id
            }
        }

        When("getScrapingSession is called with invalid id") {
            val retrieved = getCollectionSession(
                sessionId = "invalid-id",
                sessions = sessionRepository
            )
            Then("it returns null") {
                retrieved shouldBe null
            }
        }
    }
})

/**
 * In-memory repository for the engine tests. The engines run harvesting, the queue loop and the watchdog as sibling
 * coroutines on `Dispatchers.Default`, so every operation that reads and then writes the maps holds [lock]; without it
 * two coroutines could each read the same session snapshot and the later write would silently undo the earlier one.
 * Each created session gets its own id, so sessions created one after another in a spec never overwrite each other.
 * The maps stay public for assertions, which are only made after the engine's jobs have been joined.
 */
open class FakeCollectionSessionRepository : CollectionSessionRepository, CollectionQueueRepository {
    val sessions = mutableMapOf<String, CollectionSession>()
    val queuedItems = mutableMapOf<String, CollectionQueueItem>()
    val updatedItemStatuses = mutableListOf<Triple<String, QueuedItemStatus, String?>>()

    private val lock = Mutex()
    private var sessionCounter = 0

    override suspend fun createSession(target: CollectionTarget): CollectionSession {
        val sessionId = lock.withLock { "test-session-id-${++sessionCounter}" }
        val session = when (target) {
            is CollectionTarget.WebScrape.SearchSession -> SearchSession(
                id = sessionId,
                initiatedBy = target.initiatedBy,
                searchQuery = target.searchQuery,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = now(),
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                isHarvestingComplete = false,
                pauseReason = null,
                harvestError = null,
                dataSource = target.dataSource
            )

            is CollectionTarget.ApiCollection.LabelValueIndexedQuery -> LabelValueIndexedQuery(
                dataSource = DataSource.GOOGLE_BOOKS,
                id = sessionId,
                initiatedBy = target.initiatedBy,
                searchLabel = target.searchLabel,
                searchValue = target.searchValue,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = now(),
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                isHarvestingComplete = false,
                pauseReason = null
            )

            is CollectionTarget.ApiCollection.SimpleIndexedQuery -> SimpleIndexedQuery(
                dataSource = DataSource.GUTENBERG,
                id = sessionId,
                initiatedBy = target.initiatedBy,
                query = target.query,
                concurrency = target.concurrency,
                delayMs = target.delayMs,
                status = CollectionSessionStatus.PENDING,
                startedAt = now(),
                endedAt = null,
                totalHarvested = 0,
                totalScraped = 0,
                totalSuccess = 0,
                totalFailure = 0,
                externalErrors = 0,
                isHarvestingComplete = false,
                pauseReason = null
            )
        }
        lock.withLock { sessions[session.id] = session }
        return session
    }

    override suspend fun getSession(sessionId: String): CollectionSession? {
        lock.withLock {
            return sessions[sessionId]
        }
    }

    override suspend fun markHarvestingComplete(sessionId: String, harvestError: String?) {
        lock.withLock {
            val session = sessions[sessionId] ?: return
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(isHarvestingComplete = true, harvestError = harvestError)
                is LabelValueIndexedQuery -> session.copy(isHarvestingComplete = true, harvestError = harvestError)
                is SimpleIndexedQuery -> session.copy(isHarvestingComplete = true, harvestError = harvestError)
            }
        }
    }

    override suspend fun updateSessionStatus(sessionId: String, status: CollectionSessionStatus, pauseReason: String?) {
        lock.withLock {
            val session = sessions[sessionId] ?: return
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(status = status, pauseReason = pauseReason)
                is LabelValueIndexedQuery -> session.copy(status = status, pauseReason = pauseReason)
                is SimpleIndexedQuery -> session.copy(status = status, pauseReason = pauseReason)
            }
        }
    }

    override suspend fun compareAndSetStatus(
        sessionId: String,
        expected: CollectionSessionStatus,
        newStatus: CollectionSessionStatus
    ): Boolean {
        lock.withLock {
            val session = sessions[sessionId] ?: return false
            if (session.status != expected) return false
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(
                    status = newStatus,
                    pauseReason = if (newStatus == CollectionSessionStatus.PAUSED) session.pauseReason else null,
                    harvestError = if (newStatus == CollectionSessionStatus.HARVESTING) null else session.harvestError
                )

                is LabelValueIndexedQuery -> session.copy(
                    status = newStatus,
                    pauseReason = if (newStatus == CollectionSessionStatus.PAUSED) session.pauseReason else null,
                    harvestError = if (newStatus == CollectionSessionStatus.HARVESTING) null else session.harvestError
                )

                is SimpleIndexedQuery -> session.copy(
                    status = newStatus,
                    pauseReason = if (newStatus == CollectionSessionStatus.PAUSED) session.pauseReason else null,
                    harvestError = if (newStatus == CollectionSessionStatus.HARVESTING) null else session.harvestError
                )
            }
            return true
        }
    }

    override suspend fun compareAndPause(
        sessionId: String,
        expectedAnyOf: Set<CollectionSessionStatus>,
        pauseReason: String?
    ): Boolean {
        lock.withLock {
            val session = sessions[sessionId] ?: return false
            if (session.status !in expectedAnyOf) return false
            val paused = CollectionSessionStatus.PAUSED
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(status = paused, pauseReason = pauseReason)
                is LabelValueIndexedQuery -> session.copy(status = paused, pauseReason = pauseReason)
                is SimpleIndexedQuery -> session.copy(status = paused, pauseReason = pauseReason)
            }
            return true
        }
    }

    override suspend fun incrementSessionCountsRaw(
        sessionId: String,
        harvestedDelta: Int,
        scrapedDelta: Int,
        successDelta: Int,
        failureDelta: Int,
        externalErrorsDelta: Int
    ) {
        lock.withLock {
            val session = sessions[sessionId] ?: return
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(
                    totalHarvested = session.totalHarvested + harvestedDelta,
                    totalScraped = session.totalScraped + scrapedDelta,
                    totalSuccess = session.totalSuccess + successDelta,
                    totalFailure = session.totalFailure + failureDelta,
                    externalErrors = session.externalErrors + externalErrorsDelta
                )

                is LabelValueIndexedQuery -> session.copy(
                    totalHarvested = session.totalHarvested + harvestedDelta,
                    totalScraped = session.totalScraped + scrapedDelta,
                    totalSuccess = session.totalSuccess + successDelta,
                    totalFailure = session.totalFailure + failureDelta,
                    externalErrors = session.externalErrors + externalErrorsDelta
                )

                is SimpleIndexedQuery -> session.copy(
                    totalHarvested = session.totalHarvested + harvestedDelta,
                    totalScraped = session.totalScraped + scrapedDelta,
                    totalSuccess = session.totalSuccess + successDelta,
                    totalFailure = session.totalFailure + failureDelta,
                    externalErrors = session.externalErrors + externalErrorsDelta
                )
            }
        }
    }

    override suspend fun updateSessionEnd(sessionId: String, endedAt: Instant) {
        lock.withLock {
            val session = sessions[sessionId] ?: return
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(endedAt = endedAt)
                is LabelValueIndexedQuery -> session.copy(endedAt = endedAt)
                is SimpleIndexedQuery -> session.copy(endedAt = endedAt)
            }
        }
    }

    override suspend fun updateSessionConfig(sessionId: String, concurrency: Int?, delayMs: Long?) {
        lock.withLock {
            val session = sessions[sessionId] ?: return
            sessions[sessionId] = when (session) {
                is SearchSession -> session.copy(
                    concurrency = concurrency ?: session.concurrency,
                    delayMs = delayMs ?: session.delayMs
                )

                is LabelValueIndexedQuery -> session.copy(
                    concurrency = concurrency ?: session.concurrency,
                    delayMs = delayMs ?: session.delayMs
                )

                is SimpleIndexedQuery -> session.copy(
                    concurrency = concurrency ?: session.concurrency,
                    delayMs = delayMs ?: session.delayMs
                )
            }
        }
    }

    override suspend fun insertQueuedItems(items: List<CollectionQueueItem>) {
        lock.withLock {
            items.forEach { queuedItems[it.id] = it }
        }
    }

    override suspend fun getQueuedItems(sessionId: String): List<CollectionQueueItem> {
        lock.withLock {
            return queuedItems.values.filter { it.sessionId == sessionId }
        }
    }

    override suspend fun getNextPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        lock.withLock {
            return queuedItems.values
                .filter { it.sessionId == sessionId && it.status == QueuedItemStatus.PENDING }
                .take(limit)
        }
    }

    override suspend fun claimPendingItems(sessionId: String, limit: Int): List<CollectionQueueItem> {
        lock.withLock {
            val claimed = queuedItems.values
                .filter { it.sessionId == sessionId && it.status == QueuedItemStatus.PENDING }
                .take(limit)
            claimed.forEach { item ->
                val updated = when (item) {
                    is ScrapeUrl -> item.copy(status = QueuedItemStatus.PROCESSING)
                    is ApiPage -> item.copy(status = QueuedItemStatus.PROCESSING)
                }
                queuedItems[item.id] = updated
            }
            return claimed.map { item ->
                when (item) {
                    is ScrapeUrl -> item.copy(status = QueuedItemStatus.PROCESSING)
                    is ApiPage -> item.copy(status = QueuedItemStatus.PROCESSING)
                }
            }
        }
    }

    override suspend fun revertProcessingItems(sessionId: String): Int {
        lock.withLock {
            val stuck = queuedItems.values.filter { it.sessionId == sessionId && it.status == QueuedItemStatus.PROCESSING }
            stuck.forEach { item ->
                queuedItems[item.id] = when (item) {
                    is ScrapeUrl -> item.copy(status = QueuedItemStatus.PENDING)
                    is ApiPage -> item.copy(status = QueuedItemStatus.PENDING)
                }
            }
            return stuck.size
        }
    }

    override suspend fun updateItemStatus(itemId: String, status: QueuedItemStatus, errorMessage: String?) {
        lock.withLock {
            val item = queuedItems[itemId] ?: return
            val updated = when (item) {
                is ScrapeUrl -> item.copy(status = status, errorMessage = errorMessage)
                is ApiPage -> item.copy(status = status, errorMessage = errorMessage)
            }
            queuedItems[itemId] = updated
            updatedItemStatuses.add(Triple(itemId, status, errorMessage))
        }
    }

    override suspend fun getSessions(query: CollectionSessionQuery): CollectionSessionPagedResult {
        lock.withLock {
            var itemsList = sessions.values.toList()
            if (query.status != null) {
                itemsList = itemsList.filter { it.status == query.status }
            }
            if (query.type != null) {
                itemsList = itemsList.filter {
                    when (it) {
                        is CollectionSession.WebScrape -> query.type == CollectionType.SCRAPE
                        is CollectionSession.ApiCollection -> query.type == CollectionType.API
                    }
                }
            }
            if (query.dataSource != null) {
                itemsList = itemsList.filter {
                    when (it) {
                        is SearchSession -> query.dataSource == it.dataSource
                        is LabelValueIndexedQuery -> query.dataSource == DataSource.GOOGLE_BOOKS
                        is SimpleIndexedQuery -> query.dataSource == DataSource.GUTENBERG
                    }
                }
            }
            val totalCount = itemsList.size.toLong()
            val totalPages = if (query.pageSize > 0) kotlin.math.ceil(totalCount.toDouble() / query.pageSize).toInt() else 0
            val pagedItems = itemsList.drop(query.page * query.pageSize).take(query.pageSize)
            return CollectionSessionPagedResult(
                items = pagedItems,
                currentPage = query.page,
                pageSize = query.pageSize,
                totalCount = totalCount,
                totalPages = totalPages,
                hasNext = query.page < totalPages - 1,
                hasPrevious = query.page > 0
            )
        }
    }
}


private fun createApiStatePorts(
    sessionRepo: FakeCollectionSessionRepository,
    leaseRepo: ActiveSessionLeaseRepository = object : ActiveSessionLeaseRepository {
        override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
        override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
        override suspend fun releaseLease(sessionId: String, workerId: String) {}
        override suspend fun revokeLease(sessionId: String) {}
    }
): ApiIntegrationStatePorts = object : ApiIntegrationStatePorts {
    override val sessionRepository = sessionRepo
    override val queueRepository = sessionRepo
    override val leaseManager = leaseRepo
}

private fun createApiExecutionPorts(
    fetcherRef: ApiBooksPageFetcher,
    storerRef: CollectedBookStorer
): ApiIntegrationExecutionPorts = object : ApiIntegrationExecutionPorts {
    override val fetcher = fetcherRef
    override val storer = storerRef
}

/** A lease repository that grants every lease and records each session whose lease is released. */
private class ReleaseRecordingLeases : ActiveSessionLeaseRepository {
    val released = mutableListOf<String>()
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {
        released += sessionId
    }

    override suspend fun revokeLease(sessionId: String) {}
}
