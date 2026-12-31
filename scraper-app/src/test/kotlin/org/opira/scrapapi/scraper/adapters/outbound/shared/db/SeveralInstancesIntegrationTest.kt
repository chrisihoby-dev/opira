package org.opira.scrapapi.scraper.adapters.outbound.shared.db

import arrow.core.raise.catch
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeExactly
import io.kotest.matchers.longs.shouldBeInRange
import io.kotest.matchers.shouldBe
import java.sql.DriverManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.ReconciliationSummary
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.api.ApiResumePorts
import org.opira.book.application.ports.outbound.collection.session.SessionRuntimeRecorder
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.api.resumeStatefulApiIntegration
import org.opira.book.application.usecase.collection.session.reconcileOrphanedSessions
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectionQueueItem.ApiPage
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.COMPLETED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.IN_PROGRESS
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PAUSED
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus.PENDING
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.PAUSABLE_STATUSES
import org.opira.book.domain.model.book.scraped.QueuedItemStatus
import org.opira.scrapapi.scraper.adapters.outbound.shared.telemetry.ApiIntegrationEngineObserver
import org.opira.scrapapi.scraper.infrastructure.config.createPostgresDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432
private const val DATABASE = "collection-process-db"
private const val LATER_DATABASE = "later"
private const val POSTGRES_READY_LOG_OCCURRENCES = 2
private const val POSTGRES_READY_LOG_REGEX = ".*database system is ready to accept connections.*\\n"

private const val LEASE_MS = 600_000L
private const val LEASE_MARGIN_MS = 60_000L
private const val EXPIRED_LEASE_MS = -1_000L
private const val LONG_AGO_MS = 120_000L
private const val SESSIONS = 10
private const val PAGES = 3
private const val PAGE_MS = 20L
private const val POLL_MS = 10L
private const val LOCK_TIMEOUT = "5s"
private const val MAX_CONNECTIONS = 300
private const val STARTS = 3
private const val MIGRATIONS = 9L
private const val STOPPED_WORKER = "worker-of-a-stopped-instance"
private const val NEW_WORKER = "worker-of-a-healthy-instance"

/** Holds every instance until all of them have arrived, so that they act at the same moment. */
private class MeetingPoint(private val expected: Int) {
    private val arrived = AtomicInteger()
    private val everyoneIsHere = CompletableDeferred<Unit>()

    suspend fun waitForTheOthers() {
        if (arrived.incrementAndGet() == expected) everyoneIsHere.complete(Unit)
        everyoneIsHere.await()
    }
}

/** What the workers of every instance did, seen from outside. */
private class Journal {
    val startedSessions = ConcurrentLinkedQueue<String>()
    val fetchedPages = ConcurrentLinkedQueue<Pair<String, Int>>()
}

private fun targetOf(query: String) = CollectionTarget.ApiCollection.SimpleIndexedQuery(
    initiatedBy = "test-initiator",
    query = query,
    dataSource = DataSource.CROSSREF,
    concurrency = 1,
    delayMs = 0
)

/** One scraper instance: its own connections to the shared database, with recovery and engine wired as in the application. */
private class Instance(databaseUrl: String, private val journal: Journal) {
    val database: Database = createPostgresDatabase(databaseUrl, "postgres", "postgres")
    val sessions = PostgresCollectionSessionRepository(database)
    val leases = PostgresActiveSessionLeaseRepository(database)
    val queue = PostgresCollectionQueueRepository(database)

    private val observer = object : ApiIntegrationEngineObserver {
        override suspend fun onSessionStarted(sessionId: String, target: String) {
            journal.startedSessions += sessionId
        }

        override suspend fun onBatchScraped(sessionId: String, successCount: Int, failureCount: Int, externalErrors: Int) = Unit
        override suspend fun onSessionCompleted(sessionId: String) = Unit
        override suspend fun onSessionPaused(sessionId: String) = Unit
    }

    private val ports = object :
        ApiResumePorts,
        CollectionSessionRepository by sessions,
        CollectionQueueRepository by queue,
        ActiveSessionLeaseManager by leases,
        ApiIntegrationEngineObserver by observer {}

    /** One recovery. [beforeActing] runs between its reading of the abandoned sessions and its first change. */
    suspend fun recover(beforeActing: suspend () -> Unit = {}): ReconciliationSummary = reconcileOrphanedSessions(
        fetchActiveSessions = { sessions.getActiveSessions().also { beforeActing() } },
        pauseAbandoned = sessions::pauseAbandonedSession,
        recordFailure = sessions::recordSessionFailure,
    )

    /** One resume, until the session ends or this instance finds that another one has it. */
    suspend fun resume(sessionId: String) = resumeStatefulApiIntegration(
        sessionId = sessionId,
        ports = ports,
        fetchPage = ApiBooksPageFetcher { page ->
            check(page is ApiFetchQuery.SimpleIndexedQuery)
            (val query, val pageIndex) = page
            journal.fetchedPages += query to pageIndex
            delay(PAGE_MS)
            ApiFetchResult.Success(
                books = listOf(CollectedBook(ApiBookInfo(id = "$query-$pageIndex"))),
                isLastPage = pageIndex == PAGES - 1
            )
        },
        storeBooks = CollectedBookStorer { StoreOutcome.Stored(ProcessReportModel(bookProcessSuccessCount = it.size)) },
        recordRuntime = SessionRuntimeRecorder {},
    )

    /** A session that a stopped instance has left in [status]: its lease is over, its first page was being read. */
    suspend fun abandonedSession(query: String, status: CollectionSessionStatus): String {
        val session = sessions.createSession(targetOf(query))
        transaction(database) {
            CollectionSessionsTable.update({ CollectionSessionsTable.id eq session.id }) {
                it[CollectionSessionsTable.status] = status
                it[CollectionSessionsTable.startedAt] = session.startedAt.toEpochMilliseconds() - LONG_AGO_MS
            }
        }
        queue.insertQueuedItems(listOf(ApiPage("${session.id}_page_0", session.id, 0, QueuedItemStatus.PROCESSING, null)))
        leases.acquireLease(session.id, STOPPED_WORKER, EXPIRED_LEASE_MS)
        return session.id
    }

    /** How long the lease still lasts by the clock of the database, in milliseconds. */
    suspend fun timeLeftOnLease(sessionId: String): Long = database.dbQuery {
        val expiresAt = ActiveSessionLeasesTable.expiresAt
        ActiveSessionLeasesTable.select(expiresAt, DatabaseNow)
            .where { ActiveSessionLeasesTable.sessionId eq sessionId }
            .single()
            .let { it[expiresAt] - it[DatabaseNow] }
    }

    suspend fun seesSomeoneWaitingForARow(): Boolean = database.dbQuery {
        TransactionManager.current().exec("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'") {
            it.next() && it.getInt(1) > 0
        } == true
    }

    suspend fun statusOf(sessionId: String): CollectionSessionStatus? = sessions.getSession(sessionId)?.status
}

class SeveralInstancesIntegrationTest : BehaviorSpec() {

    init {
        val postgresContainer = GenericContainer(DockerImageName.parse("postgres:15-alpine"))
            .withExposedPorts(POSTGRES_PORT)
            .withEnv("POSTGRES_DB", DATABASE)
            .withEnv("POSTGRES_USER", "postgres")
            .withEnv("POSTGRES_PASSWORD", "postgres")
            // Instances that wait for each other must fail the test, not hang it.
            .withCommand("postgres", "-c", "lock_timeout=$LOCK_TIMEOUT", "-c", "max_connections=$MAX_CONNECTIONS")
            .waitingFor(Wait.forLogMessage(POSTGRES_READY_LOG_REGEX, POSTGRES_READY_LOG_OCCURRENCES))

        install(TestContainerProjectExtension(postgresContainer))

        fun urlOf(databaseName: String) =
            "jdbc:postgresql://${postgresContainer.host}:${postgresContainer.getMappedPort(POSTGRES_PORT)}/$databaseName"

        /** Runs [statements] one by one, outside any transaction, as an operator would. */
        fun administer(databaseName: String, vararg statements: String) =
            DriverManager.getConnection(urlOf(databaseName), "postgres", "postgres").use { connection ->
                connection.createStatement().use { statement -> statements.forEach(statement::execute) }
            }

        val postgresUrl = urlOf(DATABASE)

        Given("three scraper instances and an empty database") {
            When("they start at the same moment, several times over") {
                val starts = List(STARTS) { round ->
                    administer(DATABASE, "CREATE DATABASE empty_$round")
                    val meetingPoint = MeetingPoint(expected = 3)
                    val failures = withContext(Dispatchers.IO) {
                        List(3) {
                            async {
                                meetingPoint.waitForTheOthers()
                                catch({
                                    createPostgresDatabase(urlOf("empty_$round"), "postgres", "postgres")
                                    null
                                }) { it.message }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    val applied = Instance(urlOf("empty_$round"), Journal()).database.dbQuery {
                        TransactionManager.current().exec("SELECT count(*) FROM databasechangelog") { it.next(); it.getLong(1) }
                    }
                    failures to applied
                }

                Then("all of them start, and each migration is applied once") {
                    starts shouldBe List(STARTS) { emptyList<String>() to MIGRATIONS }
                }
            }
        }

        Given("two scraper instances whose clocks are an hour behind the database's") {
            administer(DATABASE, "CREATE DATABASE $LATER_DATABASE")
            // The database reads its time from the first clock_timestamp() of the search path: this one is an hour ahead.
            administer(
                LATER_DATABASE,
                "CREATE FUNCTION public.clock_timestamp() RETURNS timestamptz LANGUAGE sql VOLATILE AS " +
                    "'SELECT pg_catalog.clock_timestamp() + interval ''1 hour'''",
                "ALTER DATABASE $LATER_DATABASE SET search_path = public, pg_catalog"
            )
            val (worker, rescuer) = List(2) { Instance(urlOf(LATER_DATABASE), Journal()) }

            When("a worker takes over an expired lease, and the other instance recovers") {
                val sessionId = worker.abandonedSession("taken-over", IN_PROGRESS)

                val taken = worker.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS)
                val timeLeft = rescuer.timeLeftOnLease(sessionId)
                val summary = rescuer.recover()
                val status = worker.statusOf(sessionId)

                Then("the worker has the lease, for its whole duration by the database's clock") {
                    taken.shouldBeTrue()
                    timeLeft shouldBeInRange (LEASE_MS - LEASE_MARGIN_MS)..LEASE_MS
                }

                Then("its session goes on") {
                    status shouldBe IN_PROGRESS
                    summary.pausedCount shouldBeExactly 0
                }
            }

            When("a worker renews its lease, and the other instance recovers") {
                val sessionId = worker.abandonedSession("renewed", IN_PROGRESS)
                worker.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS)

                val renewed = worker.leases.renewLease(sessionId, NEW_WORKER, LEASE_MS)
                val timeLeft = rescuer.timeLeftOnLease(sessionId)
                rescuer.recover()
                val status = worker.statusOf(sessionId)

                Then("the lease lasts by the database's clock, and the session goes on") {
                    renewed.shouldBeTrue()
                    timeLeft shouldBeInRange (LEASE_MS - LEASE_MARGIN_MS)..LEASE_MS
                    status shouldBe IN_PROGRESS
                }
            }

            When("a session has just been created, no worker has it yet, and the other instance recovers") {
                val session = worker.sessions.createSession(targetOf("just-created"))

                val summary = rescuer.recover()
                val status = worker.statusOf(session.id)
                worker.leases.acquireLease(session.id, NEW_WORKER, LEASE_MS)
                val timeLeft = rescuer.timeLeftOnLease(session.id)

                Then("it keeps waiting for its worker") {
                    status shouldBe PENDING
                    summary.failedCount shouldBeExactly 0
                }

                Then("its first lease lasts by the database's clock too") {
                    timeLeft shouldBeInRange (LEASE_MS - LEASE_MARGIN_MS)..LEASE_MS
                }
            }

            When("the worker of a session has stopped, and the other instance recovers") {
                val sessionId = worker.abandonedSession("stopped", IN_PROGRESS)

                val summary = rescuer.recover()
                val status = worker.statusOf(sessionId)

                Then("the session is paused") {
                    status shouldBe PAUSED
                    summary.pausedCount shouldBeExactly 1
                }
            }
        }

        Given("three scraper instances on one database") {
            val journal = Journal()
            val instances = List(3) { Instance(postgresUrl, journal) }
            val (first, second, third) = instances

            fun emptyDatabase() {
                transaction(first.database) {
                    ActiveSessionLeasesTable.deleteAll()
                    CollectionQueueItemsTable.deleteAll()
                    CollectionSessionsTable.deleteAll()
                }
            }

            suspend fun <T> onEveryInstance(action: suspend (Instance) -> T): List<T> = withContext(Dispatchers.IO) {
                instances.map { async { action(it) } }.awaitAll()
            }

            When("two of them read a session as abandoned, and it is recovered and resumed before the slower one acts") {
                emptyDatabase()
                val sessionId = first.abandonedSession("resumed-early", IN_PROGRESS)

                val summary = third.recover(beforeActing = {
                    second.recover()
                    first.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS)
                    first.sessions.compareAndSetStatus(sessionId, expected = PAUSED, newStatus = IN_PROGRESS)
                })
                val status = first.statusOf(sessionId)
                val stillOwned = first.leases.renewLease(sessionId, NEW_WORKER, LEASE_MS)

                Then("the resumed run keeps its lease") {
                    stillOwned.shouldBeTrue()
                }

                Then("it goes on, and the slower one counts nothing as paused") {
                    status shouldBe IN_PROGRESS
                    summary.pausedCount shouldBeExactly 0
                }
            }

            When("a session is taken up again while a slower instance is already waiting to pause it") {
                emptyDatabase()
                val sessionId = first.abandonedSession("resumed-while-waiting", IN_PROGRESS)

                val paused = coroutineScope {
                    // The first instance is changing the row: the third one's pause has read it as abandoned, and waits.
                    val slowerPause = first.database.dbQuery {
                        CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) { it[status] = IN_PROGRESS }
                        val waiting = this@coroutineScope.async(Dispatchers.IO) {
                            third.sessions.pauseAbandonedSession(sessionId, PAUSABLE_STATUSES, "too late")
                        }
                        while (!second.seesSomeoneWaitingForARow()) delay(POLL_MS)
                        second.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS)
                        waiting
                    }
                    slowerPause.await()
                }
                val status = first.statusOf(sessionId)

                Then("the slower one looks again, sees the new lease, and leaves the session alone") {
                    paused.shouldBeFalse()
                    status shouldBe IN_PROGRESS
                }
            }

            When("one of them reads a pending session as abandoned, and another starts it before the first one acts") {
                emptyDatabase()
                val sessionId = first.abandonedSession("started-late", PENDING)

                val summary = third.recover(beforeActing = {
                    first.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS)
                    first.sessions.updateSessionStatus(sessionId, IN_PROGRESS)
                })
                val status = first.statusOf(sessionId)
                val stillOwned = first.leases.renewLease(sessionId, NEW_WORKER, LEASE_MS)

                Then("the started run keeps its lease") {
                    stillOwned.shouldBeTrue()
                }

                Then("it goes on, and nothing is counted as failed") {
                    status shouldBe IN_PROGRESS
                    summary.failedCount shouldBeExactly 0
                }
            }

            When("a pending session was read as abandoned, and its worker has only taken the lease so far") {
                emptyDatabase()
                val sessionId = first.abandonedSession("starting", PENDING)

                val summary = third.recover(beforeActing = { first.leases.acquireLease(sessionId, NEW_WORKER, LEASE_MS) })
                val status = first.statusOf(sessionId)

                Then("it is not failed under its worker") {
                    status shouldBe PENDING
                    summary.failedCount shouldBeExactly 0
                }
            }

            When("all three recover the same crashed sessions at the same time") {
                emptyDatabase()
                val sessionIds = List(SESSIONS) { first.abandonedSession("crashed-$it", IN_PROGRESS) }
                val meetingPoint = MeetingPoint(instances.size)

                val summaries = onEveryInstance { it.recover(beforeActing = meetingPoint::waitForTheOthers) }
                val statuses = sessionIds.map { first.statusOf(it) }

                Then("every session is paused, and counted by exactly one instance") {
                    statuses shouldBe List(SESSIONS) { PAUSED }
                    summaries.sumOf { it.pausedCount } shouldBeExactly SESSIONS
                    summaries.sumOf { it.failedCount } shouldBeExactly 0
                }
            }

            When("all three resume the same paused sessions at the same time") {
                emptyDatabase()
                val queries = List(SESSIONS) { "resumed-$it" }
                val sessionIds = queries.map { first.abandonedSession(it, IN_PROGRESS) }
                first.recover()
                val meetingPoint = MeetingPoint(instances.size)

                onEveryInstance { instance ->
                    meetingPoint.waitForTheOthers()
                    withContext(Dispatchers.IO) { sessionIds.map { async { instance.resume(it) } }.awaitAll() }
                }
                val ended = sessionIds.mapNotNull { first.sessions.getSession(it) }
                val leasesLeft = transaction(first.database) {
                    ActiveSessionLeasesTable.selectAll().map { it[ActiveSessionLeasesTable.sessionId] }
                }

                Then("exactly one worker runs each session") {
                    journal.startedSessions shouldContainExactlyInAnyOrder sessionIds
                }

                Then("every page is read once") {
                    journal.fetchedPages shouldContainExactlyInAnyOrder queries.flatMap { query -> List(PAGES) { query to it } }
                }

                Then("every session completes with each book counted once, and gives its lease back") {
                    ended.map { it.status to it.totalScraped } shouldBe List(SESSIONS) { COMPLETED to PAGES }
                    leasesLeft.shouldBeEmpty()
                }
            }
        }
    }
}
