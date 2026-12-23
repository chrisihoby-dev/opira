package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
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
import org.opira.book.application.usecase.collection.api.startStatefulApiIntegration
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource

private val QUIET_OBSERVER = object : ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val GRANTED = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

private fun aBook(id: String) = CollectedBook(
    BookInfo.ApiBookInfo(
        id = id, isbn = id, title = "Book $id", cover = "", category = "", detailUrl = "https://example.org/$id", description = "",
    ),
)

/** Runs a one-page-at-a-time API session against [pages] (the books of each page index), returning the pages asked for. */
private suspend fun runSession(isLastPageAt: Int?, pages: Int): Pair<List<Int>, CollectionSession> {
    val repo = FakeCollectionSessionRepository()
    val session = repo.createSession(
        CollectionTarget.ApiCollection.SimpleIndexedQuery(
            initiatedBy = "admin-123",
            query = "austen",
            dataSource = DataSource.GUTENBERG,
            concurrency = 1,
            delayMs = 0L,
        ),
    ) as CollectionSession.ApiCollection
    val asked = mutableListOf<Int>()
    val statePorts = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = GRANTED
    }
    val executionPorts = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher { query ->
            asked += query.pageIndex
            if (query.pageIndex < pages) {
                ApiFetchResult.Success(listOf(aBook("book-${query.pageIndex}")), isLastPage = query.pageIndex == isLastPageAt)
            } else {
                ApiFetchResult.Success(emptyList())
            }
        }
        override val storer = CollectedBookStorer { books ->
            StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size, bookProcessSuccessCount = books.size))
        }
    }
    startStatefulApiIntegration(session, statePorts = statePorts, executionPorts = executionPorts, engineObserver = QUIET_OBSERVER)
    return asked to repo.getSession(session.id)!!
}

class ApiLastPageTest : BehaviorSpec({

    Given("a source that says its second page is the last") {
        When("the session runs") {
            val (asked, session) = runSession(isLastPageAt = 1, pages = 5)

            Then("no page after the last one is asked for, and the session completes with every book") {
                asked shouldContainExactly listOf(0, 1)
                session.status shouldBe CollectionSessionStatus.COMPLETED
                session.totalSuccess shouldBe 2
            }
        }
    }

    Given("a source that does not say which page is the last") {
        When("the session runs") {
            val (asked, session) = runSession(isLastPageAt = null, pages = 2)

            Then("the engine keeps asking until it meets an empty page, as before") {
                asked shouldContainExactly listOf(0, 1, 2)
                session.status shouldBe CollectionSessionStatus.COMPLETED
                session.totalSuccess shouldBe 2
            }
        }
    }
})
