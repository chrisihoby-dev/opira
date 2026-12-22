package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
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
import org.opira.book.application.usecase.collection.api.apiPauseReason
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectionQueueItem
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING

private const val TIMEOUT = "Gutendex did not answer in time"
private const val BATCH_SIZE = 3

private val SILENT_OBSERVER = object : ApiIntegrationEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

private val LEASED = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

class ApiPauseReasonTest : BehaviorSpec({

    Given("an API batch whose first page answers and whose two other pages time out") {
        val repo = FakeCollectionSessionRepository()
        val session = repo.createSession(
            CollectionTarget.ApiCollection.SimpleIndexedQuery(
                initiatedBy = "admin-123",
                query = "austen",
                dataSource = DataSource.GUTENBERG,
                concurrency = BATCH_SIZE,
                delayMs = 0L,
            ),
        )
        repo.updateSessionStatus(session.id, CollectionSessionStatus.PAUSED)
        repo.insertQueuedItems(
            (0 until BATCH_SIZE).map<Int, CollectionQueueItem> { ApiPage("page-$it", session.id, it, PENDING, null) },
        )
        val statePorts = object : ApiIntegrationStatePorts {
            override val sessionRepository = repo
            override val queueRepository = repo
            override val leaseManager = LEASED
        }
        val executionPorts = object : ApiIntegrationExecutionPorts {
            override val fetcher = ApiBooksPageFetcher { query ->
                if (query.pageIndex == 0) ApiFetchResult.Success(emptyList()) else ApiFetchResult.FatalError.GenericError(TIMEOUT)
            }
            override val storer = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel()) }
        }

        When("the session runs") {
            resumeStatefulApiIntegration(
                sessionId = session.id,
                statePorts = statePorts,
                executionPorts = executionPorts,
                engineObserver = SILENT_OBSERVER,
            )
            val finalSession = repo.getSession(session.id)!!

            Then("it pauses, saying how many pages failed and why, in the source's words") {
                finalSession.status shouldBe CollectionSessionStatus.PAUSED
                finalSession.pauseReason shouldBe "2 pages could not be fetched: $TIMEOUT. Resume the session to retry them."
            }

            Then("the failed pages are back in the queue for the resume") {
                repo.queuedItems.getValue("page-1").status shouldBe PENDING
                repo.queuedItems.getValue("page-2").status shouldBe PENDING
            }
        }
    }

    Given("the wording of an API pause reason") {
        Then("one page is singular") {
            apiPauseReason(listOf("Rate limited by Gutendex (429)")) shouldBe
                "1 page could not be fetched: Rate limited by Gutendex (429). Resume the session to retry them."
        }

        Then("each distinct cause is given once, without doubled full stops") {
            apiPauseReason(listOf("$TIMEOUT.", TIMEOUT, "Gutendex kept failing (503)")) shouldBe
                "3 pages could not be fetched: $TIMEOUT; Gutendex kept failing (503). Resume the session to retry them."
        }

        Then("blank causes are left out") {
            apiPauseReason(listOf(" ")) shouldBe "1 page could not be fetched. Resume the session to retry them."
        }
    }
})
