package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationExecutionPorts
import org.opira.book.application.ports.outbound.collection.api.ApiIntegrationStatePorts
import org.opira.book.application.ports.outbound.collection.observer.ApiIntegrationEngineObserver
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PARTIALLY_COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.DataSource

private val NOBODY = object : ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val ALWAYS_GRANTED = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

private fun page(index: Int, isLast: Boolean = false) = ApiFetchResult.Success(
    listOf(CollectedBook(BookInfo.ApiBookInfo(id = "p$index", isbn = "", title = "t", cover = "", category = "", detailUrl = "", description = ""))),
    isLastPage = isLast,
)

/** An API session against [source], which answers a page index. */
private class SourceRun(private val concurrency: Int, var source: (Int) -> ApiFetchResult) {
    private val repo = FakeCollectionSessionRepository()
    private val state = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = ALWAYS_GRANTED
    }
    private val execution = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher { query ->
            asked += query.pageIndex
            check(asked.size < 100) { "The engine keeps asking for pages" }
            source(query.pageIndex)
        }
        override val storer = CollectedBookStorer { items ->
            stored += items.filterIsInstance<CollectedBook>().map { it.bookInfo.id }
            StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = items.size, bookProcessSuccessCount = items.size))
        }
    }
    private lateinit var id: String
    val asked = mutableListOf<Int>()
    val stored = mutableListOf<String>()

    suspend fun start(): CollectionSession {
        val session = repo.createSession(
            CollectionTarget.ApiCollection.SimpleIndexedQuery(
                initiatedBy = "admin", query = "q", dataSource = DataSource.CROSSREF, concurrency = concurrency, delayMs = 0L,
            ),
        ) as CollectionSession.ApiCollection
        id = session.id
        startStatefulApiIntegration(session, statePorts = state, executionPorts = execution, engineObserver = NOBODY)
        return repo.sessions.getValue(id)
    }

    suspend fun resumeWith(concurrency: Int): CollectionSession {
        repo.updateSessionConfig(id, concurrency, null)
        resumeStatefulApiIntegration(id, statePorts = state, executionPorts = execution, engineObserver = NOBODY)
        return repo.sessions.getValue(id)
    }
}

class FailedApiPagesTest : BehaviorSpec({

    listOf(1, 2, 3).forEach { concurrency ->
        Given("a source of five pages whose second page cannot be read, with concurrency $concurrency") {
            val run = SourceRun(concurrency) {
                when {
                    it == 1 -> ApiFetchResult.PageError("answered 400.")
                    it > 4 -> ApiFetchResult.Success(emptyList(), isLastPage = true)
                    else -> page(it, isLast = it == 4)
                }
            }

            When("the session runs") {
                val session = run.start()

                Then("the pages after it are collected") {
                    run.stored shouldContainExactlyInAnyOrder listOf("p0", "p2", "p3", "p4")
                }

                Then("the session says that it is not complete, which page is missing and why") {
                    session.status shouldBe PARTIALLY_COMPLETED
                    session.harvestError shouldBe "Page 2 could not be read: answered 400."
                    session.externalErrors shouldBe 1
                }
            }
        }

        Given("a source that refuses every page after its third one, with concurrency $concurrency") {
            val run = SourceRun(concurrency) { if (it < 3) page(it) else ApiFetchResult.PageError("answered 400") }

            When("the session runs") {
                val session = run.start()

                Then("it collects the three pages and stops asking after a few refusals") {
                    run.stored shouldContainExactlyInAnyOrder listOf("p0", "p1", "p2")
                    session.status shouldBe PARTIALLY_COMPLETED
                    (run.asked.size <= 3 + 3 + concurrency) shouldBe true
                }
            }
        }
    }

    Given("a source where one page in two cannot be read") {
        val run = SourceRun(concurrency = 1) { if (it % 2 == 1) ApiFetchResult.PageError("answered 400") else page(it, isLast = it == 10) }

        When("the session runs") {
            val session = run.start()

            Then("failures that are not in a row do not stop it") {
                run.asked shouldContainExactly (0..10).toList()
                session.harvestError shouldBe "Pages 2, 4, 6, 8, 10 could not be read: answered 400."
            }
        }
    }

    listOf(2 to 3, 2 to 5, 3 to 2, 3 to 1).forEach { (before, after) ->
        Given("a source of twelve pages that limits the session at the fifth one, with concurrency $before") {
            val run = SourceRun(before) { if (it >= 4) ApiFetchResult.FatalError.RateLimitExceeded("too many requests") else page(it) }

            When("the session is resumed with concurrency $after") {
                val paused = run.start()
                run.source = { if (it < 12) page(it) else ApiFetchResult.Success(emptyList()) }
                val session = run.resumeWith(after)

                Then("no page is skipped and none is stored twice") {
                    paused.status shouldBe PAUSED
                    run.stored shouldContainExactlyInAnyOrder (0..11).map { "p$it" }
                    session.status shouldBe COMPLETED
                }
            }
        }
    }
})
