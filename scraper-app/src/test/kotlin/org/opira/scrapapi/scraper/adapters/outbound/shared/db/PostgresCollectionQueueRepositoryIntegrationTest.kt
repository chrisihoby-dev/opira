package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ScrapeUrl
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.FAILED
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PENDING
import org.opira.book.domain.model.book.scraped.QueuedItemStatus.PROCESSING
import org.opira.scrapapi.scraper.infrastructure.config.createPostgresDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432
private const val POSTGRES_READY_LOG_OCCURRENCES = 2
private const val POSTGRES_READY_LOG_REGEX = ".*database system is ready to accept connections.*\\n"
private const val CLAIM_LIMIT = 10
private const val STUCK_COUNT = 2

private fun url(id: String, sessionId: String, status: QueuedItemStatus = PENDING) =
    ScrapeUrl(id, sessionId, "https://www.gutenberg.org/ebooks/$id", "ean-$id", status, null)

class PostgresCollectionQueueRepositoryIntegrationTest : BehaviorSpec() {

    init {
        val postgresContainer = GenericContainer(DockerImageName.parse("postgres:15-alpine"))
            .withExposedPorts(POSTGRES_PORT)
            .withEnv("POSTGRES_DB", "collection-process-db")
            .withEnv("POSTGRES_USER", "postgres")
            .withEnv("POSTGRES_PASSWORD", "postgres")
            .waitingFor(Wait.forLogMessage(POSTGRES_READY_LOG_REGEX, POSTGRES_READY_LOG_OCCURRENCES))

        install(TestContainerProjectExtension(postgresContainer))

        val postgresUrl = "jdbc:postgresql://${postgresContainer.host}:${postgresContainer.getMappedPort(POSTGRES_PORT)}/collection-process-db"
        val database: Database = createPostgresDatabase(postgresUrl, "postgres", "postgres")
        val repository = PostgresCollectionQueueRepository(database)

        // Container-level hook: leaf `Then` assertions read the database and must not be wiped.
        beforeContainer {
            transaction(database) { CollectionQueueItemsTable.deleteWhere { CollectionQueueItemsTable.id neq "" } }
        }

        suspend fun statusOf(sessionId: String, itemId: String): QueuedItemStatus? =
            repository.getQueuedItems(sessionId).firstOrNull { it.id == itemId }?.status

        Given("a queue where a stopped worker left claimed items in PROCESSING") {

            When("the items are reverted before the session resumes") {
                repository.insertQueuedItems(
                    listOf(
                        url("claimed-1", "session-a"),
                        url("claimed-2", "session-a"),
                        url("finished", "session-a", COMPLETED),
                        url("failed", "session-a", FAILED),
                        url("other-session", "session-b"),
                        ApiPage("api-page", "session-a", 3, COMPLETED, null),
                    )
                )
                // Claim exactly as the queue worker does, then pretend the worker died.
                val claimed = repository.claimPendingItems("session-a", CLAIM_LIMIT)
                repository.claimPendingItems("session-b", CLAIM_LIMIT)
                val reverted = repository.revertProcessingItems("session-a")

                Then("only that session's PROCESSING items go back to PENDING") {
                    claimed.size shouldBe STUCK_COUNT
                    reverted shouldBe STUCK_COUNT
                    claimed.forEach { statusOf("session-a", it.id) shouldBe PENDING }
                }

                Then("finished and failed items keep their status") {
                    statusOf("session-a", "finished") shouldBe COMPLETED
                    statusOf("session-a", "failed") shouldBe FAILED
                    statusOf("session-a", "api-page") shouldBe COMPLETED
                }

                Then("another session's in-flight items are not touched") {
                    statusOf("session-b", "other-session") shouldBe PROCESSING
                }

                Then("reverted items can be claimed again") {
                    val reclaimed = repository.claimPendingItems("session-a", CLAIM_LIMIT).map { it.id }.toSet()
                    reclaimed shouldBe setOf("claimed-1", "claimed-2")
                }
            }

            When("there is nothing in flight") {
                repository.insertQueuedItems(listOf(url("waiting", "session-a")))
                val reverted = repository.revertProcessingItems("session-a")

                Then("it is a harmless no-op that reports zero and leaves PENDING items alone") {
                    reverted shouldBe 0
                    statusOf("session-a", "waiting") shouldBe PENDING
                }
            }
        }
    }
}
