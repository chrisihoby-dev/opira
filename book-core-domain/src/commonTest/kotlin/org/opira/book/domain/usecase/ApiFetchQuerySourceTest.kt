package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainOnly
import io.kotest.matchers.collections.shouldNotBeEmpty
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
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.DataSource

private val SILENT_OBSERVER = object : ApiIntegrationEngineObserver {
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

/** Runs an API session whose source answers with no books at once, and returns the source named by every page query. */
private suspend fun sourcesAskedFor(target: CollectionTarget.ApiCollection): List<DataSource> {
    val repo = FakeCollectionSessionRepository()
    val session = repo.createSession(target) as CollectionSession.ApiCollection
    val sources = mutableListOf<DataSource>()
    val statePorts = object : ApiIntegrationStatePorts {
        override val sessionRepository = repo
        override val queueRepository = repo
        override val leaseManager = ALWAYS_GRANTED
    }
    val executionPorts = object : ApiIntegrationExecutionPorts {
        override val fetcher = ApiBooksPageFetcher { query ->
            sources += query.dataSource
            ApiFetchResult.Success(emptyList())
        }
        override val storer = CollectedBookStorer { books -> StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size)) }
    }
    startStatefulApiIntegration(session, statePorts = statePorts, executionPorts = executionPorts, engineObserver = SILENT_OBSERVER)
    return sources
}

class ApiFetchQuerySourceTest : BehaviorSpec({

    Given("a Gutenberg session, whose pages are asked with a plain search text") {
        val target = CollectionTarget.ApiCollection.SimpleIndexedQuery(
            initiatedBy = "admin-123",
            query = "austen",
            dataSource = DataSource.GUTENBERG,
            concurrency = 1,
            delayMs = 0L,
        )

        When("the session runs") {
            val sources = sourcesAskedFor(target)

            Then("every page query names Gutenberg, so the adapters can route it whatever its shape") {
                sources.shouldNotBeEmpty()
                sources shouldContainOnly listOf(DataSource.GUTENBERG)
            }
        }
    }

    Given("a Google Books session, whose pages are asked with a label and a value") {
        val target = CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            initiatedBy = "admin-123",
            searchLabel = "intitle",
            searchValue = "kotlin",
            dataSource = DataSource.GOOGLE_BOOKS,
            concurrency = 1,
            delayMs = 0L,
        )

        When("the session runs") {
            val sources = sourcesAskedFor(target)

            Then("every page query names Google Books") {
                sources.shouldNotBeEmpty()
                sources shouldContainOnly listOf(DataSource.GOOGLE_BOOKS)
            }
        }
    }
})
