package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.usecase.collection.scraping.executeHarvesting
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.domain.model.book.scraped.CollectionSession.WebScrape
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource

private val noLeases = object : ActiveSessionLeaseRepository {
    override suspend fun acquireLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun renewLease(sessionId: String, workerId: String, leaseDurationMs: Long): Boolean = true
    override suspend fun releaseLease(sessionId: String, workerId: String) {}
    override suspend fun revokeLease(sessionId: String) {}
}

private open class QuietObserver : ScrapingEngineObserver {
    override suspend fun onSessionStarted(sessionId: String, target: String) {}
    override suspend fun onHarvestCompleted(sessionId: String, count: Int) {}
    override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) {}
    override suspend fun onSessionCompleted(sessionId: String) {}
    override suspend fun onSessionFailed(sessionId: String, error: String) {}
    override suspend fun onSessionPaused(sessionId: String) {}
}

/**
 * Runs the harvest stage of a session in HARVESTING to its end. With [pauseAtHarvestEnd], an admin pauses the session
 * at the moment the harvest reports its end: after the harvester has read the session and before it records the end,
 * the window in which a pause used to be overwritten.
 */
private class HarvestEndRun(pauseAtHarvestEnd: Boolean) {
    val repo = FakeCollectionSessionRepository()

    private val observer = object : QuietObserver() {
        override suspend fun onHarvestCompleted(sessionId: String, count: Int) {
            if (pauseAtHarvestEnd) {
                pauseStatefulScraping(
                    sessionId = sessionId,
                    sessions = repo,
                    pauser = repo,
                    pausedObserver = QuietObserver(),
                )
            }
        }
    }

    suspend fun run(): CollectionSessionAfterHarvest {
        val target = CollectionTarget.WebScrape.SearchSession(
            initiatedBy = "admin-123",
            searchQuery = "Mystery",
            dataSource = DataSource.BOOKS_TO_SCRAPE,
            concurrency = 1,
            delayMs = 0L,
        )
        val sessionId = repo.createSession(target).id
        repo.updateSessionStatus(sessionId, CollectionSessionStatus.HARVESTING)
        val harvesting = repo.getSession(sessionId).shouldBeInstanceOf<WebScrape>()

        executeHarvesting(
            session = harvesting,
            parentJob = null,
            ports = ScrapingEnginePorts(repo, noLeases, observer),
            harvestCatalog = NOTHING_TO_HARVEST,
        )

        val after = repo.getSession(sessionId)!!
        return CollectionSessionAfterHarvest(after.status, after.isHarvestingComplete)
    }
}

private data class CollectionSessionAfterHarvest(val status: CollectionSessionStatus, val harvestComplete: Boolean)

class HarvestEndPauseTest : BehaviorSpec({

    Given("a session whose harvest reaches its end with nobody intervening") {
        val after = HarvestEndRun(pauseAtHarvestEnd = false).run()

        Then("it is HARVESTED and its harvest is recorded as complete") {
            after.status shouldBe CollectionSessionStatus.HARVESTED
            after.harvestComplete shouldBe true
        }
    }

    Given("a session paused at the moment its harvest reaches its end") {
        val after = HarvestEndRun(pauseAtHarvestEnd = true).run()

        Then("it stays PAUSED: the end of the harvest never overwrites the pause") {
            after.status shouldBe CollectionSessionStatus.PAUSED
        }

        Then("its harvest is still recorded as complete, so a resume goes straight to the queue") {
            after.harvestComplete shouldBe true
        }
    }
})
