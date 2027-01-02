package org.opira.scrapapi.scraper.infrastructure.config

import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.ResumeCollectionUseCase
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.ActiveSessionLeaseManager
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.CollectionSessionRepository
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432

private const val FIRST_CONCURRENCY = 1
private const val FIRST_DELAY_MS = 100L
private const val ASKED_CONCURRENCY = 4
private const val ASKED_DELAY_MS = 700L

private const val LEASE_MS = 600_000L
private const val OTHER_INSTANCE = "worker-of-another-instance"

/** Long enough for a resume that is refused to have done all that it does. */
private val A_REFUSED_RESUME = 1_500.milliseconds
private val TAKEN_UP_WITHIN = 10.seconds

class ResumeSettingsTest : BehaviorSpec({

    val postgres = GenericContainer(DockerImageName.parse("postgres:15-alpine"))
        .withExposedPorts(POSTGRES_PORT)
        .withEnv("POSTGRES_PASSWORD", "postgres")
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2))
    install(TestContainerProjectExtension(postgres))

    /** Runs [check] with the service wired as in production, and one session in [status]. */
    suspend fun withSession(
        status: CollectionSessionStatus,
        check: suspend (session: CollectionSession, sessions: CollectionSessionRepository, resume: ResumeCollectionUseCase, leases: ActiveSessionLeaseManager) -> Unit
    ) = testApplication {
        val postgresUrl = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(POSTGRES_PORT)}/postgres"
        application { configureScraperContext(scraperTestConfig(postgresUrl)) }
        startApplication()
        val sessions: CollectionSessionRepository by application.dependencies
        val leases: ActiveSessionLeaseManager by application.dependencies
        val resume: ResumeCollectionUseCase by application.dependencies
        val session = sessions.createSession(
            CollectionTarget.ApiCollection.SimpleIndexedQuery(
                initiatedBy = "an-admin",
                dataSource = DataSource.GUTENBERG,
                query = "austen",
                concurrency = FIRST_CONCURRENCY,
                delayMs = FIRST_DELAY_MS
            )
        )
        sessions.updateSessionStatus(session.id, status)
        check(session, sessions, resume, leases)
    }

    fun CollectionSession?.pace() = (this as? CollectionSession.ApiCollection)?.let { it.concurrency to it.delayMs }

    Given("a session that another instance is running") {
        When("a resume that comes too late asks for another pace") {
            Then("the pace of the running session does not change") {
                withSession(CollectionSessionStatus.IN_PROGRESS) { session, sessions, resume, leases ->
                    leases.acquireLease(session.id, OTHER_INSTANCE, LEASE_MS) shouldBe true

                    resume(session.id, ASKED_CONCURRENCY, ASKED_DELAY_MS)
                    delay(A_REFUSED_RESUME)

                    sessions.getSession(session.id).pace() shouldBe (FIRST_CONCURRENCY to FIRST_DELAY_MS)
                }
            }
        }
    }

    Given("a paused session") {
        When("a resume asks for another pace") {
            Then("the session is taken up at that pace") {
                withSession(CollectionSessionStatus.PAUSED) { session, sessions, resume, _ ->
                    resume(session.id, ASKED_CONCURRENCY, ASKED_DELAY_MS)

                    eventually(TAKEN_UP_WITHIN) {
                        val resumed = sessions.getSession(session.id)
                        resumed?.status shouldNotBe CollectionSessionStatus.PAUSED
                        resumed.pace() shouldBe (ASKED_CONCURRENCY to ASKED_DELAY_MS)
                    }
                }
            }
        }

        When("a resume asks for a shorter delay only") {
            Then("the session keeps the rest of its pace") {
                withSession(CollectionSessionStatus.PAUSED) { session, sessions, resume, _ ->
                    resume(session.id, null, ASKED_DELAY_MS)

                    eventually(TAKEN_UP_WITHIN) {
                        sessions.getSession(session.id).pace() shouldBe (FIRST_CONCURRENCY to ASKED_DELAY_MS)
                    }
                }
            }
        }
    }
})
