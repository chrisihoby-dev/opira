package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.time.Clock.System.now
import kotlinx.coroutines.delay
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.opira.scrapapi.scraper.infrastructure.config.createPostgresDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432
private const val POSTGRES_READY_LOG_OCCURRENCES = 2
private const val POSTGRES_READY_LOG_REGEX = ".*database system is ready to accept connections.*\\n"
private const val LEASE_DURATION_MS = 30_000L
private const val SHORT_LEASE_DURATION_MS = 50L
private const val SLEEP_AFTER_EXPIRY_MS = 80L
private const val EXTENDED_LEASE_DURATION_MS = 60_000L

class PostgresActiveSessionLeaseRepositoryIntegrationTest : BehaviorSpec() {

    init {
        val postgresContainer = GenericContainer(DockerImageName.parse("postgres:15-alpine"))
            .withExposedPorts(POSTGRES_PORT)
            .withEnv("POSTGRES_DB", "collection-process-db")
            .withEnv("POSTGRES_USER", "postgres")
            .withEnv("POSTGRES_PASSWORD", "postgres")
            .waitingFor(Wait.forLogMessage(POSTGRES_READY_LOG_REGEX, POSTGRES_READY_LOG_OCCURRENCES))

        install(TestContainerProjectExtension(postgresContainer))

        val postgresHost = postgresContainer.host
        val postgresPort = postgresContainer.getMappedPort(POSTGRES_PORT)
        val postgresUrl = "jdbc:postgresql://$postgresHost:$postgresPort/collection-process-db"

        val database: Database = createPostgresDatabase(postgresUrl, "postgres", "postgres")
        val leaseRepository = PostgresActiveSessionLeaseRepository(database)

        beforeEach {
            transaction(database) {
                ActiveSessionLeasesTable.deleteWhere { ActiveSessionLeasesTable.sessionId neq "" }
            }
        }

        Given("an active session lease repository") {

            When("acquiring a lease on an unleased session") {
                Then("it succeeds and persists the lease record") {
                    val sessionId = "session-unleased-1"
                    val workerId = "worker-node-1"

                    val acquired = leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    acquired.shouldBeTrue()

                    val leaseRow = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                    }

                    leaseRow.shouldNotBe(null)
                    leaseRow?.get(ActiveSessionLeasesTable.workerId) shouldBe workerId
                    val expiresAt = leaseRow?.get(ActiveSessionLeasesTable.expiresAt) ?: 0L
                    (expiresAt > now().toEpochMilliseconds()).shouldBeTrue()
                }
            }

            When("a different worker tries to acquire an active unexpired lease") {
                Then("it is rejected and ownership is preserved") {
                    val sessionId = "session-active-1"
                    val owningWorker = "worker-node-primary"
                    val contendingWorker = "worker-node-sibling"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = owningWorker,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    val contenderAcquired = leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = contendingWorker,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    contenderAcquired.shouldBeFalse()

                    val currentWorker = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                            ?.get(ActiveSessionLeasesTable.workerId)
                    }

                    currentWorker shouldBe owningWorker
                }
            }

            When("the owning worker re-acquires its own lease") {
                Then("it succeeds and extends the lease") {
                    val sessionId = "session-reacquire-1"
                    val workerId = "worker-node-1"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    val reacquired = leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = EXTENDED_LEASE_DURATION_MS
                    )

                    reacquired.shouldBeTrue()
                }
            }

            When("a competing worker attempts to claim an expired lease") {
                Then("the recovering worker successfully claims the lease") {
                    val sessionId = "session-expired-1"
                    val deadWorker = "worker-crashed"
                    val recoveringWorker = "worker-recovering"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = deadWorker,
                        leaseDurationMs = SHORT_LEASE_DURATION_MS
                    )

                    delay(SLEEP_AFTER_EXPIRY_MS)

                    val stolen = leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = recoveringWorker,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    stolen.shouldBeTrue()

                    val currentWorker = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                            ?.get(ActiveSessionLeasesTable.workerId)
                    }

                    currentWorker shouldBe recoveringWorker
                }
            }

            When("the owning worker renews an active lease") {
                Then("it succeeds and updates the expiry time") {
                    val sessionId = "session-renew-1"
                    val workerId = "worker-node-1"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    val renewed = leaseRepository.renewLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = EXTENDED_LEASE_DURATION_MS
                    )

                    renewed.shouldBeTrue()
                }
            }

            When("a non-owning worker tries to renew a lease") {
                Then("it is rejected") {
                    val sessionId = "session-renew-unowned-1"
                    val owner = "worker-owner"
                    val imposter = "worker-imposter"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = owner,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    val imposterRenewed = leaseRepository.renewLease(
                        sessionId = sessionId,
                        workerId = imposter,
                        leaseDurationMs = EXTENDED_LEASE_DURATION_MS
                    )

                    imposterRenewed.shouldBeFalse()
                }
            }

            When("the owning worker releases its lease") {
                Then("the lease row is removed") {
                    val sessionId = "session-release-1"
                    val workerId = "worker-node-1"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    leaseRepository.releaseLease(sessionId = sessionId, workerId = workerId)

                    val remaining = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                    }

                    remaining shouldBe null
                }
            }

            When("a non-owning worker tries to release a lease") {
                Then("the lease is not deleted") {
                    val sessionId = "session-release-mismatch-1"
                    val owner = "worker-owner"
                    val other = "worker-other"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = owner,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    leaseRepository.releaseLease(sessionId = sessionId, workerId = other)

                    val remaining = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                    }

                    remaining.shouldNotBe(null)
                }
            }

            When("a lease is revoked unconditionally") {
                Then("the lease is deleted regardless of worker identity") {
                    val sessionId = "session-revoke-1"
                    val workerId = "worker-node-1"

                    leaseRepository.acquireLease(
                        sessionId = sessionId,
                        workerId = workerId,
                        leaseDurationMs = LEASE_DURATION_MS
                    )

                    leaseRepository.revokeLease(sessionId = sessionId)

                    val remaining = transaction(database) {
                        ActiveSessionLeasesTable
                            .selectAll()
                            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
                            .singleOrNull()
                    }

                    remaining shouldBe null
                }
            }
        }
    }
}
