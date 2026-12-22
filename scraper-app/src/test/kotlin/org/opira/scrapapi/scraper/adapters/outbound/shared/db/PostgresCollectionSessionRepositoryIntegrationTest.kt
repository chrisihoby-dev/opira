package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Clock.System.now
import kotlin.time.Instant
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.usecase.collection.session.reconcileOrphanedSessions
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionQuery
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.scrapapi.scraper.infrastructure.config.createPostgresDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432
private const val POSTGRES_READY_LOG_OCCURRENCES = 2
private const val POSTGRES_READY_LOG_REGEX = ".*database system is ready to accept connections.*\\n"
private const val DEFAULT_CONCURRENCY = 1
private const val DEFAULT_DELAY_MS = 0L
private const val EXPIRED_OFFSET_MS = 10_000L
private const val FUTURE_LEASE_OFFSET_MS = 30_000L
private const val FRESH_PENDING_OFFSET_MS = 10_000L
private const val AGED_PENDING_OFFSET_MS = 120_000L
private const val OLDER_SESSION_OFFSET_MS = 500_000L
private const val NEWER_SESSION_OFFSET_MS = 200_000L
private const val EXPECTED_ACTIVE_COUNT = 2

class PostgresCollectionSessionRepositoryIntegrationTest : BehaviorSpec() {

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
        val repository = PostgresCollectionSessionRepository(database)

        beforeEach {
            transaction(database) {
                ActiveSessionLeasesTable.deleteWhere { ActiveSessionLeasesTable.sessionId neq "" }
                CollectionSessionsTable.deleteWhere { CollectionSessionsTable.id neq "" }
            }
        }

        Given("PostgresCollectionSessionRepository with active and orphaned sessions") {

            When("querying getActiveSessions with multi-pod lease scenarios") {
                val nowMs = now().toEpochMilliseconds()

                // 1. IN_PROGRESS with NO lease (orphaned session from legacy / unleased worker)
                insertSessionRecord(
                    database = database,
                    id = "session-in-progress-no-lease",
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )

                // 2. IN_PROGRESS with ACTIVE unexpired lease (sibling pod is actively working on it)
                insertSessionRecord(
                    database = database,
                    id = "session-in-progress-active-lease",
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-in-progress-active-lease",
                    workerId = "worker-sibling-healthy",
                    expiresAtMs = nowMs + FUTURE_LEASE_OFFSET_MS
                )

                // 3. IN_PROGRESS with EXPIRED lease (crashed worker pod)
                insertSessionRecord(
                    database = database,
                    id = "session-in-progress-expired-lease",
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-in-progress-expired-lease",
                    workerId = "worker-crashed",
                    expiresAtMs = nowMs - EXPIRED_OFFSET_MS
                )

                // 4. HARVESTING with ACTIVE unexpired lease
                insertSessionRecord(
                    database = database,
                    id = "session-harvesting-active-lease",
                    status = CollectionSessionStatus.HARVESTING,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-harvesting-active-lease",
                    workerId = "worker-sibling-harvesting",
                    expiresAtMs = nowMs + FUTURE_LEASE_OFFSET_MS
                )

                // 5. HARVESTING with EXPIRED lease
                insertSessionRecord(
                    database = database,
                    id = "session-harvesting-expired-lease",
                    status = CollectionSessionStatus.HARVESTING,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-harvesting-expired-lease",
                    workerId = "worker-crashed-harvesting",
                    expiresAtMs = nowMs - EXPIRED_OFFSET_MS
                )

                // 5b. HARVESTED (harvest done, queue not yet started) with ACTIVE lease and with EXPIRED lease
                insertSessionRecord(
                    database = database,
                    id = "session-harvested-active-lease",
                    status = CollectionSessionStatus.HARVESTED,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-harvested-active-lease",
                    workerId = "worker-sibling-harvested",
                    expiresAtMs = nowMs + FUTURE_LEASE_OFFSET_MS
                )
                insertSessionRecord(
                    database = database,
                    id = "session-harvested-expired-lease",
                    status = CollectionSessionStatus.HARVESTED,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS
                )
                insertLeaseRecord(
                    database = database,
                    sessionId = "session-harvested-expired-lease",
                    workerId = "worker-crashed-harvested",
                    expiresAtMs = nowMs - EXPIRED_OFFSET_MS
                )

                // 6. PENDING created recently (< 60s grace period)
                insertSessionRecord(
                    database = database,
                    id = "session-pending-fresh",
                    status = CollectionSessionStatus.PENDING,
                    startedAtMs = nowMs - FRESH_PENDING_OFFSET_MS
                )

                // 7. PENDING created long ago (> 60s grace period - abandoned before startup)
                insertSessionRecord(
                    database = database,
                    id = "session-pending-abandoned",
                    status = CollectionSessionStatus.PENDING,
                    startedAtMs = nowMs - AGED_PENDING_OFFSET_MS
                )

                // 8. Terminal sessions (COMPLETED, PAUSED, FAILED)
                insertSessionRecord(
                    database = database,
                    id = "session-terminal-completed",
                    status = CollectionSessionStatus.COMPLETED,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS,
                    endedAtMs = nowMs
                )
                insertSessionRecord(
                    database = database,
                    id = "session-terminal-paused",
                    status = CollectionSessionStatus.PAUSED,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS
                )
                insertSessionRecord(
                    database = database,
                    id = "session-terminal-failed",
                    status = CollectionSessionStatus.FAILED,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS,
                    endedAtMs = nowMs
                )

                val activeSessions = repository.getActiveSessions()
                val activeSessionIds = activeSessions.map { it.id }

                Then("it returns unleased in-progress sessions") {
                    activeSessionIds shouldContain "session-in-progress-no-lease"
                }

                Then("it excludes sessions actively leased by a healthy sibling pod") {
                    activeSessionIds shouldNotContain "session-in-progress-active-lease"
                    activeSessionIds shouldNotContain "session-harvesting-active-lease"
                }

                Then("it returns sessions whose leases have expired for recovery") {
                    activeSessionIds shouldContain "session-in-progress-expired-lease"
                    activeSessionIds shouldContain "session-harvesting-expired-lease"
                }

                Then("it recovers HARVESTED sessions whose worker died, but not ones a sibling pod still owns") {
                    activeSessionIds shouldContain "session-harvested-expired-lease"
                    activeSessionIds shouldNotContain "session-harvested-active-lease"
                }

                Then("it excludes fresh pending sessions within the 60s grace period") {
                    activeSessionIds shouldNotContain "session-pending-fresh"
                }

                Then("it includes abandoned pending sessions exceeding the grace period") {
                    activeSessionIds shouldContain "session-pending-abandoned"
                }

                Then("it excludes all terminal status sessions") {
                    activeSessionIds shouldNotContain "session-terminal-completed"
                    activeSessionIds shouldNotContain "session-terminal-paused"
                    activeSessionIds shouldNotContain "session-terminal-failed"
                }
            }

            When("querying active sessions with ordering (exercising the composite status index)") {
                val nowMs = now().toEpochMilliseconds()

                insertSessionRecord(
                    database = database,
                    id = "session-order-older",
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - OLDER_SESSION_OFFSET_MS
                )
                insertSessionRecord(
                    database = database,
                    id = "session-order-newer",
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )

                val activeSessions = repository.getActiveSessions()

                Then("results are ordered by started_at DESC") {
                    activeSessions shouldHaveSize EXPECTED_ACTIVE_COUNT
                    activeSessions[0].id shouldBe "session-order-newer"
                    activeSessions[1].id shouldBe "session-order-older"
                }
            }

            When("performing compareAndSetStatus") {
                val nowMs = now().toEpochMilliseconds()
                val sessionId = "session-cas-test"

                insertSessionRecord(
                    database = database,
                    id = sessionId,
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs
                )

                val casMismatch = repository.compareAndSetStatus(
                    sessionId = sessionId,
                    expected = CollectionSessionStatus.HARVESTING,
                    newStatus = CollectionSessionStatus.PAUSED
                )

                val casMatch = repository.compareAndSetStatus(
                    sessionId = sessionId,
                    expected = CollectionSessionStatus.IN_PROGRESS,
                    newStatus = CollectionSessionStatus.PAUSED
                )

                val updatedSession = repository.getSession(sessionId)

                Then("it returns false when expected status does not match") {
                    casMismatch.shouldBeFalse()
                }

                Then("it returns true and updates status when expected status matches") {
                    casMatch.shouldBeTrue()
                    updatedSession?.status shouldBe CollectionSessionStatus.PAUSED
                }
            }

            When("recording a session failure") {
                val nowMs = now().toEpochMilliseconds()
                val sessionId = "session-failure-test"
                val failureReason = "Unrecoverable worker crash"
                val endedAt = Instant.fromEpochMilliseconds(nowMs)

                insertSessionRecord(
                    database = database,
                    id = sessionId,
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = nowMs - NEWER_SESSION_OFFSET_MS
                )

                val failed = repository.recordSessionFailure(
                    sessionId = sessionId,
                    expected = CollectionSessionStatus.IN_PROGRESS,
                    error = failureReason,
                    endedAt = endedAt
                )

                val failedSession = repository.getSession(sessionId)

                Then("it marks the session as FAILED with error and endedAt") {
                    failed.shouldBeTrue()
                    failedSession?.status shouldBe CollectionSessionStatus.FAILED
                    failedSession?.harvestError shouldBe failureReason
                    failedSession?.endedAt shouldNotBe null
                }
            }

            When("recovery fails a session it read as abandoned in PENDING, which a worker starts in the meantime") {
                val sessionId = "session-started-during-recovery"
                insertSessionRecord(
                    database = database,
                    id = sessionId,
                    status = CollectionSessionStatus.PENDING,
                    startedAtMs = now().toEpochMilliseconds() - AGED_PENDING_OFFSET_MS
                )

                // Wired as the application wires recovery; the worker's start lands between recovery's read and its write.
                val summary = reconcileOrphanedSessions(
                    fetchActiveSessions = {
                        repository.getActiveSessions().also {
                            repository.updateSessionStatus(sessionId, CollectionSessionStatus.HARVESTING)
                        }
                    },
                    pauser = repository,
                    recordFailure = repository::recordSessionFailure,
                    leaseRevoker = PostgresActiveSessionLeaseRepository(database),
                )
                val session = repository.getSession(sessionId)

                Then("the started session keeps its status and is not counted as failed") {
                    session?.status shouldBe CollectionSessionStatus.HARVESTING
                    session?.harvestError shouldBe null
                    session?.endedAt shouldBe null
                    summary.failedCount shouldBe 0
                }
            }

            When("recording which build owns a session") {
                val sessionId = "session-runtime-test"
                insertSessionRecord(
                    database = database,
                    id = sessionId,
                    status = CollectionSessionStatus.IN_PROGRESS,
                    startedAtMs = now().toEpochMilliseconds()
                )

                val untouched = repository.getSession(sessionId)
                repository.recordSessionRuntime(sessionId = sessionId, build = "edbe066a (dirty)")
                val recorded = repository.getSession(sessionId)
                repository.recordSessionRuntime(sessionId = sessionId, build = null)
                val relocated = repository.getSession(sessionId)

                Then("a session that never recorded it has no build") {
                    untouched?.build shouldBe null
                }

                Then("the build is stored without touching the rest of the session") {
                    recorded?.build shouldBe "edbe066a (dirty)"
                    recorded?.status shouldBe CollectionSessionStatus.IN_PROGRESS
                    recorded?.startedAt shouldBe untouched?.startedAt
                }

                Then("a later run replaces it, and an unknown build is stored as unknown, not kept from before") {
                    relocated?.build shouldBe null
                }
            }
        }

        // beforeEach empties the tables before every leaf Then, so each When captures what it needs first.
        Given("PostgresCollectionSessionRepository creating sessions for every kind of target") {

            When("a Gutenberg search session is created") {
                val created = repository.createSession(
                    CollectionTarget.WebScrape.SearchSession(
                        initiatedBy = "alice",
                        searchQuery = "Dickens",
                        dataSource = DataSource.BOOKS_TO_SCRAPE,
                        concurrency = 3,
                        delayMs = 250L
                    )
                )
                val stored = repository.getSession(created.id)

                Then("it is stored as a pending scrape with its query, concurrency and delay") {
                    val session = stored.shouldBeInstanceOf<CollectionSession.WebScrape.SearchSession>()
                    session.searchQuery shouldBe "Dickens"
                    session.dataSource shouldBe DataSource.BOOKS_TO_SCRAPE
                    session.concurrency shouldBe 3
                    session.delayMs shouldBe 250L
                    session.initiatedBy shouldBe "alice"
                    session.status shouldBe CollectionSessionStatus.PENDING
                    session.totalHarvested shouldBe 0
                    session.isHarvestingComplete.shouldBeFalse()
                }

                Then("the returned session carries the same identity and settings") {
                    val returned = created.shouldBeInstanceOf<CollectionSession.WebScrape.SearchSession>()
                    returned.searchQuery shouldBe "Dickens"
                    returned.concurrency shouldBe 3
                    returned.status shouldBe CollectionSessionStatus.PENDING
                }
            }

            When("an API session with a label and a value is created") {
                val created = repository.createSession(
                    CollectionTarget.ApiCollection.LabelValueIndexedQuery(
                        initiatedBy = "bob",
                        searchLabel = "isbn",
                        searchValue = "9780441172719",
                        dataSource = DataSource.GOOGLE_BOOKS,
                        concurrency = 2,
                        delayMs = 100L
                    )
                )
                val stored = repository.getSession(created.id)

                Then("it is stored as an API session for Google Books with its label and value") {
                    val session = stored.shouldBeInstanceOf<CollectionSession.ApiCollection.LabelValueIndexedQuery>()
                    session.searchLabel shouldBe "isbn"
                    session.searchValue shouldBe "9780441172719"
                    session.dataSource shouldBe DataSource.GOOGLE_BOOKS
                    session.concurrency shouldBe 2
                    session.delayMs shouldBe 100L
                    session.initiatedBy shouldBe "bob"
                }

                Then("the returned session carries the label and value") {
                    val returned = created.shouldBeInstanceOf<CollectionSession.ApiCollection.LabelValueIndexedQuery>()
                    returned.searchLabel shouldBe "isbn"
                    returned.searchValue shouldBe "9780441172719"
                }
            }

            When("an API session with a simple query is created") {
                val created = repository.createSession(
                    CollectionTarget.ApiCollection.SimpleIndexedQuery(
                        initiatedBy = "carol",
                        query = "kotlin",
                        dataSource = DataSource.GUTENBERG,
                        concurrency = 4,
                        delayMs = 0L
                    )
                )
                val stored = repository.getSession(created.id)

                Then("it is stored as an API session for Open Library with its query") {
                    val session = stored.shouldBeInstanceOf<CollectionSession.ApiCollection.SimpleIndexedQuery>()
                    session.query shouldBe "kotlin"
                    session.dataSource shouldBe DataSource.GUTENBERG
                    session.concurrency shouldBe 4
                    session.initiatedBy shouldBe "carol"
                }

                Then("the returned session carries the query") {
                    created.shouldBeInstanceOf<CollectionSession.ApiCollection.SimpleIndexedQuery>().query shouldBe "kotlin"
                }
            }

            When("an unknown session id is read") {
                val missing = repository.getSession("does-not-exist")

                Then("no session is returned") {
                    missing shouldBe null
                }
            }
        }

        Given("PostgresCollectionSessionRepository updating a running session") {
            val sessionId = "session-lifecycle"

            When("counters are incremented twice") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.incrementSessionCountsRaw(sessionId, harvestedDelta = 5, scrapedDelta = 4, successDelta = 3, failureDelta = 1, externalErrorsDelta = 2)
                repository.incrementSessionCountsRaw(sessionId, harvestedDelta = 1, scrapedDelta = 1, successDelta = 1, failureDelta = 0, externalErrorsDelta = 0)
                val session = repository.getSession(sessionId)

                Then("each counter holds the sum of its deltas") {
                    session?.totalHarvested shouldBe 6
                    session?.totalScraped shouldBe 5
                    session?.totalSuccess shouldBe 4
                    session?.totalFailure shouldBe 1
                    session?.externalErrors shouldBe 2
                }
            }

            When("the end time is recorded") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                val endedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L)
                repository.updateSessionEnd(sessionId, endedAt)
                val session = repository.getSession(sessionId)

                Then("the session carries that end time") {
                    session?.endedAt shouldBe endedAt
                }
            }

            When("harvesting is marked complete, first without and then with an error") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.HARVESTING, now().toEpochMilliseconds())
                repository.markHarvestingComplete(sessionId, harvestError = null)
                val withoutError = repository.getSession(sessionId)
                repository.markHarvestingComplete(sessionId, harvestError = "catalog stalled")
                val withError = repository.getSession(sessionId)

                Then("the flag is set and the error stays empty until one is given") {
                    withoutError?.isHarvestingComplete?.shouldBeTrue()
                    withoutError?.harvestError shouldBe null
                    withError?.isHarvestingComplete?.shouldBeTrue()
                    withError?.harvestError shouldBe "catalog stalled"
                }
            }

            When("the status moves to PAUSED with a reason, then to IN_PROGRESS without one") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseReason = "rate limited")
                val paused = repository.getSession(sessionId)
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.IN_PROGRESS, pauseReason = null)
                val resumed = repository.getSession(sessionId)

                Then("the pause reason is kept while paused and cleared once the session resumes") {
                    paused?.status shouldBe CollectionSessionStatus.PAUSED
                    paused?.pauseReason shouldBe "rate limited"
                    resumed?.status shouldBe CollectionSessionStatus.IN_PROGRESS
                    resumed?.pauseReason shouldBe null
                }
            }

            When("a paused session is set to PAUSED again without a new reason") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseReason = "first reason")
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseReason = null)
                val session = repository.getSession(sessionId)

                Then("the earlier pause reason is not overwritten") {
                    session?.pauseReason shouldBe "first reason"
                }
            }

            When("compare-and-set moves a session to HARVESTING after an earlier harvest error") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.PAUSED, now().toEpochMilliseconds())
                repository.markHarvestingComplete(sessionId, harvestError = "old failure")
                val moved = repository.compareAndSetStatus(sessionId, CollectionSessionStatus.PAUSED, CollectionSessionStatus.HARVESTING)
                val session = repository.getSession(sessionId)

                Then("the move succeeds and the old harvest error is cleared") {
                    moved.shouldBeTrue()
                    session?.status shouldBe CollectionSessionStatus.HARVESTING
                    session?.harvestError shouldBe null
                }
            }

            When("compare-and-set resumes a session that was paused with a reason") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseReason = "books not saved")
                val moved = repository.compareAndSetStatus(sessionId, CollectionSessionStatus.PAUSED, CollectionSessionStatus.IN_PROGRESS)
                val session = repository.getSession(sessionId)

                Then("the reason of the pause that is over is cleared") {
                    moved.shouldBeTrue()
                    session?.status shouldBe CollectionSessionStatus.IN_PROGRESS
                    session?.pauseReason shouldBe null
                }
            }

            When("compare-and-pause meets a session in progress") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                val paused = repository.compareAndPause(sessionId, PAUSABLE_STATUSES, pauseReason = "source unavailable")
                val session = repository.getSession(sessionId)

                Then("it pauses the session and records the reason in the same step") {
                    paused.shouldBeTrue()
                    session?.status shouldBe CollectionSessionStatus.PAUSED
                    session?.pauseReason shouldBe "source unavailable"
                }
            }

            When("compare-and-pause meets a session that has failed, or was already paused with a reason") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.FAILED, now().toEpochMilliseconds())
                val pausedFailed = repository.compareAndPause(sessionId, PAUSABLE_STATUSES, pauseReason = "too late")
                val failed = repository.getSession(sessionId)
                val pausedId = "session-paused-by-admin"
                insertSessionRecord(database, pausedId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionStatus(pausedId, CollectionSessionStatus.PAUSED, pauseReason = "admin pause")
                val pausedAgain = repository.compareAndPause(pausedId, PAUSABLE_STATUSES, pauseReason = "engine pause")
                val alreadyPaused = repository.getSession(pausedId)

                Then("nothing changes: the status and the earlier reason are kept") {
                    pausedFailed.shouldBeFalse()
                    failed?.status shouldBe CollectionSessionStatus.FAILED
                    failed?.pauseReason shouldBe null
                    pausedAgain.shouldBeFalse()
                    alreadyPaused?.pauseReason shouldBe "admin pause"
                }
            }

            When("compare-and-pause without a reason meets a session resumed after an earlier pause") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionStatus(sessionId, CollectionSessionStatus.PAUSED, pauseReason = "rate limited")
                repository.compareAndSetStatus(sessionId, CollectionSessionStatus.PAUSED, CollectionSessionStatus.HARVESTING)
                val paused = repository.compareAndPause(sessionId, PAUSABLE_STATUSES, pauseReason = null)
                val session = repository.getSession(sessionId)

                Then("it pauses the session and leaves no reason behind, not the earlier one") {
                    paused.shouldBeTrue()
                    session?.status shouldBe CollectionSessionStatus.PAUSED
                    session?.pauseReason shouldBe null
                }
            }

            When("compare-and-pause meets an unknown session") {
                val paused = repository.compareAndPause("no-such-session", PAUSABLE_STATUSES, pauseReason = "anything")

                Then("it reports that nothing was paused") {
                    paused.shouldBeFalse()
                }
            }

            When("the concurrency alone, then the delay alone, are changed") {
                insertSessionRecord(database, sessionId, CollectionSessionStatus.IN_PROGRESS, now().toEpochMilliseconds())
                repository.updateSessionConfig(sessionId, concurrency = 7, delayMs = null)
                val afterConcurrency = repository.getSession(sessionId)
                repository.updateSessionConfig(sessionId, concurrency = null, delayMs = 900L)
                val afterDelay = repository.getSession(sessionId)

                Then("each call changes only the value it was given") {
                    val first = afterConcurrency.shouldBeInstanceOf<CollectionSession.WebScrape>()
                    first.concurrency shouldBe 7
                    first.delayMs shouldBe DEFAULT_DELAY_MS
                    val second = afterDelay.shouldBeInstanceOf<CollectionSession.WebScrape>()
                    second.concurrency shouldBe 7
                    second.delayMs shouldBe 900L
                }
            }
        }

        Given("PostgresCollectionSessionRepository listing sessions with filters and paging") {
            val march10 = Instant.parse("2026-03-10T12:00:00Z").toEpochMilliseconds()
            val march11 = Instant.parse("2026-03-11T12:00:00Z").toEpochMilliseconds()
            val march12 = Instant.parse("2026-03-12T12:00:00Z").toEpochMilliseconds()

            fun query(
                page: Int = 0,
                pageSize: Int = 10,
                status: CollectionSessionStatus? = null,
                type: CollectionType? = null,
                dataSource: DataSource? = null,
                startDate: String? = null,
                endDate: String? = null,
                initiatedBy: String? = null,
            ) = CollectionSessionQuery(page, pageSize, status, type, dataSource, startDate, endDate, initiatedBy)

            When("scrape sessions of several statuses, initiators and days and one API session exist") {
                insertSessionRecord(database, "s-old", CollectionSessionStatus.COMPLETED, march10, initiatedBy = "alice")
                insertSessionRecord(database, "s-mid", CollectionSessionStatus.FAILED, march11, initiatedBy = "bob")
                insertSessionRecord(database, "s-new", CollectionSessionStatus.COMPLETED, march12, initiatedBy = "alice")
                val apiId = repository.createSession(
                    CollectionTarget.ApiCollection.SimpleIndexedQuery(
                        initiatedBy = "carol",
                        query = "kotlin",
                        dataSource = DataSource.GUTENBERG
                    )
                ).id

                val unfiltered = repository.getSessions(query()).items.map { it.id }
                val failedOnly = repository.getSessions(query(status = CollectionSessionStatus.FAILED)).items.map { it.id }
                val apiOnly = repository.getSessions(query(type = CollectionType.API)).items.map { it.id }
                val scrapeOnly = repository.getSessions(query(type = CollectionType.SCRAPE)).items.map { it.id }
                val openLibraryOnly = repository.getSessions(query(dataSource = DataSource.GUTENBERG)).items.map { it.id }
                val gutenbergOnly = repository.getSessions(query(dataSource = DataSource.BOOKS_TO_SCRAPE)).items.map { it.id }
                val aliceOnly = repository.getSessions(query(initiatedBy = "alice")).items.map { it.id }
                val plainDateDay = repository.getSessions(
                    query(startDate = "2026-03-11", endDate = "2026-03-11", type = CollectionType.SCRAPE)
                ).items.map { it.id }
                val timestampRange = repository.getSessions(
                    query(startDate = "2026-03-11T12:00:00Z", endDate = "2026-03-12T11:59:59Z", type = CollectionType.SCRAPE)
                ).items.map { it.id }
                val malformed = shouldThrow<IllegalArgumentException> { repository.getSessions(query(startDate = "11/03/2026")) }

                Then("they are listed newest first when no filter is given") {
                    unfiltered shouldContainExactly listOf(apiId, "s-new", "s-mid", "s-old")
                }

                Then("a status filter keeps only that status") {
                    failedOnly shouldContainExactly listOf("s-mid")
                }

                Then("a type filter separates scrapes from API sessions") {
                    apiOnly shouldContainExactly listOf(apiId)
                    scrapeOnly shouldContainExactly listOf("s-new", "s-mid", "s-old")
                }

                Then("a data source filter keeps only that source") {
                    openLibraryOnly shouldContainExactly listOf(apiId)
                    gutenbergOnly shouldContainExactly listOf("s-new", "s-mid", "s-old")
                }

                Then("an initiator filter keeps only that user's sessions") {
                    aliceOnly shouldContainExactly listOf("s-new", "s-old")
                }

                Then("a date range with plain dates covers the whole of each boundary day") {
                    plainDateDay shouldContainExactly listOf("s-mid")
                }

                Then("a date range with full timestamps is honoured to the second") {
                    timestampRange shouldContainExactly listOf("s-mid")
                }

                Then("a malformed date is rejected with a clear message") {
                    malformed.message shouldBe "Invalid date format: 11/03/2026. Expected YYYY-MM-DD or ISO-8601."
                }
            }

            When("five scrape sessions are listed two per page") {
                (1..5).forEach { index ->
                    insertSessionRecord(database, "page-$index", CollectionSessionStatus.COMPLETED, march10 + index)
                }
                val first = repository.getSessions(query(page = 0, pageSize = 2))
                val middle = repository.getSessions(query(page = 1, pageSize = 2))
                val last = repository.getSessions(query(page = 2, pageSize = 2))

                Then("the first page holds the newest two and has only a next page") {
                    first.totalCount shouldBe 5L
                    first.totalPages shouldBe 3
                    first.items.map { it.id } shouldContainExactly listOf("page-5", "page-4")
                    first.hasPrevious.shouldBeFalse()
                    first.hasNext.shouldBeTrue()
                }

                Then("the middle page has both neighbours") {
                    middle.items.map { it.id } shouldContainExactly listOf("page-3", "page-2")
                    middle.hasPrevious.shouldBeTrue()
                    middle.hasNext.shouldBeTrue()
                }

                Then("the last page holds the oldest one and has only a previous page") {
                    last.items.map { it.id } shouldContainExactly listOf("page-1")
                    last.hasNext.shouldBeFalse()
                    last.hasPrevious.shouldBeTrue()
                }
            }
        }
    }

    private fun insertSessionRecord(
        database: Database,
        id: String,
        status: CollectionSessionStatus,
        startedAtMs: Long,
        endedAtMs: Long? = null,
        initiatedBy: String = "test-initiator"
    ) {
        transaction(database) {
            CollectionSessionsTable.insert {
                it[CollectionSessionsTable.id] = id
                it[CollectionSessionsTable.type] = CollectionType.SCRAPE
                it[CollectionSessionsTable.dataSource] = DataSource.BOOKS_TO_SCRAPE
                it[CollectionSessionsTable.searchText] = "Test Search"
                it[CollectionSessionsTable.searchLabel] = null
                it[CollectionSessionsTable.searchValue] = null
                it[CollectionSessionsTable.status] = status
                it[CollectionSessionsTable.startedAt] = startedAtMs
                it[CollectionSessionsTable.endedAt] = endedAtMs
                it[CollectionSessionsTable.totalHarvested] = 0
                it[CollectionSessionsTable.totalScraped] = 0
                it[CollectionSessionsTable.totalSuccess] = 0
                it[CollectionSessionsTable.totalFailure] = 0
                it[CollectionSessionsTable.externalErrors] = 0
                it[CollectionSessionsTable.isHarvestingComplete] = false
                it[CollectionSessionsTable.concurrency] = DEFAULT_CONCURRENCY
                it[CollectionSessionsTable.delayMs] = DEFAULT_DELAY_MS
                it[CollectionSessionsTable.pauseReason] = null
                it[CollectionSessionsTable.harvestError] = null
                it[CollectionSessionsTable.initiatedBy] = initiatedBy
            }
        }
    }

    private fun insertLeaseRecord(
        database: Database,
        sessionId: String,
        workerId: String,
        expiresAtMs: Long
    ) {
        transaction(database) {
            ActiveSessionLeasesTable.insert {
                it[ActiveSessionLeasesTable.sessionId] = sessionId
                it[ActiveSessionLeasesTable.workerId] = workerId
                it[ActiveSessionLeasesTable.expiresAt] = expiresAtMs
            }
        }
    }
}
