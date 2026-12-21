package org.opira.scrapapi.scraper.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.plugins.resources.get
import io.ktor.client.plugins.resources.post
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.Conflict
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.plugins.di.resolve
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.opira.book.application.ports.inbound.collection.PauseCollectionUseCase
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.SearchCatalogHarvester
import org.opira.book.application.ports.outbound.collection.scraping.UrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.observer.ScrapingEngineObserver
import org.opira.book.application.ports.outbound.collection.session.ActiveSessionLeaseRepository
import org.opira.book.application.ports.outbound.collection.session.CollectionSessionRepository
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.usecase.collection.scraping.pauseStatefulScraping
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.RouteInfos.BookInfosRoute
import org.opira.common.config.apiJsonConfig
import org.opira.common.routes.CollectionRoute.Session
import org.opira.common.routes.CollectionRoute.Session.Pause
import org.opira.common.routes.CollectionRoute.Session.Resume
import org.opira.common.routes.CollectionRoute.Session.Start
import org.opira.common.routes.CollectionRoute.Session.Status
import org.opira.common.routes.CollectionRoute.Sessions
import org.opira.common.routes.CollectionRoute.UrlsToScrap
import org.opira.common.utils.accessToken
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.scrapapi.scraper.adapters.inbound.configureScraperRouting
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.StatefulCollectionProgress
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.BooksCollectionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionSessionResponse
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionSessionsPagedResponse
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.CollectionTypeDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.DataSourceDto
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.ResumeSessionRequest
import org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos.UrlsToCollectRequest
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.ActiveSessionLeasesTable
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.CollectionSessionsTable
import org.opira.scrapapi.scraper.adapters.outbound.shared.db.CollectionQueueItemsTable
import org.opira.scrapapi.scraper.application.ports.outbound.auth.TokenRevocationChecker
import org.opira.scrapapi.scraper.infrastructure.config.configureContext
import org.opira.scrapapi.scraper.infrastructure.config.createPostgresDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432
private const val POSTGRES_READY_LOG_OCCURRENCES = 2
private const val POSTGRES_READY_LOG_REGEX = ".*database system is ready to accept connections.*\\n"
private const val HARVEST_COUNT = 3
private const val SCRAP_SIMULATION_DELAY_MS = 500L
private const val WAIT_POLL_MS = 50L

// How long a test waits for a session to reach a status. The poll stops as soon as it does; the budget is wide because
// a busy CI runner once needed 1.2 s for one batch, and the former 40 polls of 50 ms ran out (Release PR #8).
private const val POLL_BUDGET_SECONDS = 15
private const val EXPECTED_PAUSED_AND_COMPLETED_UPDATES = 2

// Pace limits for Books to Scrape (session log 2026-12-03, decision DB2), asked through the routes.
private const val TOO_MANY_REQUESTS_AT_ONCE = 50
private const val BOOKS_TO_SCRAPE_MOST_REQUESTS_AT_ONCE = 10
private const val NEGATIVE_DELAY_MS = -500L

class CollectionRoutingIntegrationTest : BehaviorSpec() {

    init {
        // Start a PostgreSQL Testcontainer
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

        // Initialize the exposed database connection for schema setup/cleanup in tests
        val database = createPostgresDatabase(postgresUrl, "postgres", "postgres")

        beforeEach {
            transaction(database) {
                SchemaUtils.drop(CollectionQueueItemsTable, CollectionSessionsTable)
                SchemaUtils.create(CollectionSessionsTable, CollectionQueueItemsTable)
            }
        }

        // Mocks for stateful scraping process
        val mockBookUrlHarvester = SearchCatalogHarvester { _, handler ->
            handler(
                listOf(
                    BookInfosRoute(ean = "9780134685991", url = "https://example.com/book1"),
                    BookInfosRoute(ean = "9780132350884", url = "https://example.com/book2"),
                    BookInfosRoute(ean = "9780131103627", url = "https://example.com/book3")
                )
            )
        }

        val mockScopedConverter = ScopedUrlToScrapedItemConverter { scrapItemsInfoFn ->
            val mockConverter = UrlToScrapedItemConverter { route ->
                // Small delay to simulate scraping execution, which helps testing pause/resume state transitions
                delay(SCRAP_SIMULATION_DELAY_MS.milliseconds)
                CollectedBook(BookInfo.ScrapedBookInfo(
                    title = "Test Book ${route.url}",
                    price = "19.99",
                    cover = "https://example.com/cover.jpg",
                    category = "Computer Science",
                    detailUrl = route.url,
                    description = "Description for ${route.url}",
                    isbn = if (route is BookInfosRoute) route.ean else "0000000000",
                    id = "id_${route.url.hashCode()}"
                ))
            }
            scrapItemsInfoFn(mockConverter)
        }

        val mockCollectedBookStorer = CollectedBookStorer { books ->
            ProcessReportModel(
                bookProcessedCount = books.size,
                bookProcessSuccessCount = books.size,
                bookProcessFailureCount = 0,
                externalErrorsCount = 0
            )
        }

        val mockApiBooksPageFetcher = ApiBooksPageFetcher { query ->
            if (query.pageIndex == 0) {
                ApiFetchResult.Success(
                    listOf(
                        CollectedBook(
                            BookInfo.ApiBookInfo(
                                title = "Integration Test API Book",
                                id = "api_book_1",
                                authors = listOf("API Author"),
                                isbn = "1234567890",
                                publishedDate = "2024"
                            )
                        )
                    )
                )
            } else {
                ApiFetchResult.Success(emptyList())
            }
        }

        Given("Collection Session API endpoints") {

            When("starting a collection session") {
                Then("it should start the session and fetch its completed status") {
                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val startResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.SCRAPE,
                                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                    searchText = "Refactoring"
                                )
                            )
                        }

                        startResponse shouldHaveStatus OK
                        val startMap = startResponse.body<Map<String, String>>()
                        val sessionId = startMap["sessionId"]
                        sessionId shouldNotBe null

                        // Verify that the status can be retrieved and eventually reaches COMPLETED
                        val currentStatus = pollUntil(
                            read = {
                                val statusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                                    headers { append(Authorization, "Bearer $accessToken") }
                                }
                                statusResponse shouldHaveStatus OK
                                statusResponse.body<CollectionSessionResponse>().status
                            },
                            done = { it == "COMPLETED" },
                        )

                        currentStatus shouldBe "COMPLETED"

                        // Fetch final status to verify counters

                        val finalStatusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        finalStatusResponse shouldHaveStatus OK
                        val finalSession = finalStatusResponse.body<CollectionSessionResponse>()
                        finalSession.totalHarvested shouldBe HARVEST_COUNT
                        finalSession.totalScraped shouldBe HARVEST_COUNT
                        finalSession.totalSuccess shouldBe HARVEST_COUNT
                        finalSession.totalFailure shouldBe 0
                    }
                }
            }

            When("starting an API collection session for Google Books") {
                Then("it should start the API session and progress to COMPLETED") {
                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }
                            dependencies.provide<ApiBooksPageFetcher> { mockApiBooksPageFetcher }

                            configureContext()
                            configureScraperRouting()
                        }

                        val startResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.API,
                                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                                    label = "intitle",
                                    query = "Kotlin"
                                )
                            )
                        }

                        startResponse shouldHaveStatus OK
                        val startMap = startResponse.body<Map<String, String>>()
                        val sessionId = startMap["sessionId"]
                        sessionId shouldNotBe null

                        val currentStatus = pollUntil(
                            read = {
                                val statusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                                    headers { append(Authorization, "Bearer $accessToken") }
                                }
                                statusResponse shouldHaveStatus OK
                                statusResponse.body<CollectionSessionResponse>().status
                            },
                            done = { it == "COMPLETED" },
                        )

                        currentStatus shouldBe "COMPLETED"

                        val finalStatusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        finalStatusResponse shouldHaveStatus OK
                        val finalSession = finalStatusResponse.body<CollectionSessionResponse>()
                        finalSession.totalHarvested shouldBe 1
                        finalSession.totalScraped shouldBe 1
                        finalSession.totalSuccess shouldBe 1
                        finalSession.totalFailure shouldBe 0
                    }
                }
            }

            When("the harvester fails after harvesting some books") {
                Then("the resumable session is paused with the error as its reason") {
                    val failingHarvester = SearchCatalogHarvester { _, handler ->
                        handler(listOf(BookInfosRoute(ean = "9780134685991", url = "https://example.com/book1")))
                        error("Simulated Gutenberg Harvester Crash")
                    }

                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { failingHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val startResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.SCRAPE,
                                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                    searchText = "Refactoring"
                                )
                            )
                        }

                        startResponse shouldHaveStatus OK
                        val startMap = startResponse.body<Map<String, String>>()
                        val sessionId = startMap["sessionId"]
                        sessionId shouldNotBe null

                        // Poll status until the failure handler pauses the session
                        val currentStatus = pollUntil(
                            read = {
                                val statusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                                    headers { append(Authorization, "Bearer $accessToken") }
                                }
                                statusResponse shouldHaveStatus OK
                                statusResponse.body<CollectionSessionResponse>().status
                            },
                            done = { it == "PAUSED" },
                        )

                        currentStatus shouldBe "PAUSED"

                        // Fetch the paused session to verify the reason and that it can be resumed
                        val finalStatusResponse = clientTest.get(Status(sessionId = sessionId!!)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        finalStatusResponse shouldHaveStatus OK
                        val finalSession = finalStatusResponse.body<CollectionSessionResponse>()
                        finalSession.totalHarvested shouldBe 1
                        finalSession.pauseReason shouldBe "Harvesting interrupted by error: Simulated Gutenberg Harvester Crash"
                        finalSession.canResume shouldBe true
                    }
                }
            }

            When("another worker marks the session FAILED while it is still harvesting") {
                Then("the harvest stops and the session stays FAILED instead of being paused") {
                    val harvestEnded = CompletableDeferred<Unit>()
                    val failedMidHarvest = SearchCatalogHarvester { session, handler ->
                        try {
                            // Another worker's recovery fails the session while this one still holds it.
                            transaction(database) {
                                CollectionSessionsTable.update({ CollectionSessionsTable.id eq session.id }) {
                                    it[CollectionSessionsTable.status] = CollectionSessionStatus.FAILED
                                }
                            }
                            // The next batch finds the session FAILED, which stops the harvest.
                            handler(listOf(BookInfosRoute(ean = "9780134685991", url = "https://example.com/book1")))
                        } finally {
                            harvestEnded.complete(Unit)
                        }
                    }

                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { failedMidHarvest }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val startResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.SCRAPE,
                                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                    searchText = "Refactoring"
                                )
                            )
                        }
                        startResponse shouldHaveStatus OK
                        val sessionId = startResponse.body<Map<String, String>>()["sessionId"]
                        sessionId shouldNotBe null

                        // The harvester runs under the session's lease, and the engine releases the lease only once the
                        // harvest's failure has been handled: a released lease after the harvest means the engine is done.
                        withTimeout(POLL_BUDGET_SECONDS.seconds) { harvestEnded.await() }
                        val leaseHeld = pollUntil(
                            read = {
                                transaction(database) {
                                    ActiveSessionLeasesTable.selectAll()
                                        .where { ActiveSessionLeasesTable.sessionId eq sessionId!! }
                                        .count() > 0
                                }
                            },
                            done = { held -> !held },
                        )
                        leaseHeld shouldBe false

                        val finalSession = clientTest.get(Status(sessionId = sessionId!!)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }.body<CollectionSessionResponse>()
                        finalSession.status shouldBe "FAILED"
                        finalSession.pauseReason shouldBe null
                    }
                }
            }

            When("querying a non-existent session id") {
                Then("it should handle session not found gracefully with 404 NotFound") {
                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val response = clientTest.get(Status(Session(), "non-existent-session-id")) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus NotFound
                    }
                }
            }

            When("an admin's token is one the auth server no longer accepts, after a logout") {
                Then("the request is refused with 401 Unauthorized") {
                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { true } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val response = clientTest.get(Sessions(page = 0, pageSize = 10)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus Unauthorized
                    }
                }
            }

            When("pausing and resuming a stateful collection session, asking for a pace outside the limits each time") {
                Then("it should pause the session and resume to COMPLETED, at a pace brought back within the limits") {
                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        // Start session
                        val startResponse = clientTest.post(Start(Session())) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.SCRAPE,
                                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                    searchText = "Refactoring",
                                    concurrency = TOO_MANY_REQUESTS_AT_ONCE
                                )
                            )
                        }

                        startResponse shouldHaveStatus OK
                        val sessionId = startResponse.body<Map<String, String>>()["sessionId"]!!

                        // Wait until session is pausable
                        val isPausable = pollUntil(
                            read = {
                                clientTest.get(Status(sessionId = sessionId)) {
                                    headers { append(Authorization, "Bearer $accessToken") }
                                }.body<CollectionSessionResponse>().canPause
                            },
                            done = { it },
                        )
                        isPausable shouldBe true

                        val pauseResponse = clientTest.post(Pause(sessionId = sessionId)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        pauseResponse shouldHaveStatus OK
                        pauseResponse.body<Map<String, String>>()["status"] shouldBe "paused"

                        // Wait a moment for the current processing batch to pause
                        delay(WAIT_POLL_MS.milliseconds)

                        // Verify that the status is PAUSED
                        val statusResponse = clientTest.get(Status(sessionId = sessionId)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        val session = statusResponse.body<CollectionSessionResponse>()
                        session.status shouldBe "PAUSED"
                        // It was started with the most requests at once that Books to Scrape allows
                        session.concurrency shouldBe BOOKS_TO_SCRAPE_MOST_REQUESTS_AT_ONCE

                        // Resume session, asking for no request at all at once and a negative delay
                        val resumeResponse = clientTest.post(Resume(sessionId = sessionId)) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(ResumeSessionRequest(concurrency = 0, delayMs = NEGATIVE_DELAY_MS))
                        }
                        resumeResponse shouldHaveStatus OK
                        resumeResponse.body<Map<String, String>>()["status"] shouldBe "resuming"

                        // Verify that the status eventually transitions to COMPLETED
                        val currentSession = pollUntil(
                            read = {
                                clientTest.get(Status(sessionId = sessionId)) {
                                    headers { append(Authorization, "Bearer $accessToken") }
                                }.body<CollectionSessionResponse>()
                            },
                            done = { it.status == "COMPLETED" },
                        )

                        currentSession.status shouldBe "COMPLETED"
                        // It ran one request at a time with no delay, instead of pausing on its first batch
                        currentSession.concurrency shouldBe 1
                        currentSession.delayMs shouldBe 0L
                    }
                }
            }

            When("streaming progress updates over WebSocket") {
                Then("it should stream progress frames until COMPLETED") {
                    testApplication {
                        val clientTest = createClient {
                            install(WebSockets)
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        // Start session
                        val startResponse = clientTest.post(Start(Session())) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.SCRAPE,
                                    dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
                                    searchText = "Refactoring"
                                )
                            )
                        }

                        startResponse shouldHaveStatus OK
                        val sessionId = startResponse.body<Map<String, String>>()["sessionId"]!!

                        // Connect to websocket stream
                        val progressUpdates = mutableListOf<StatefulCollectionProgress>()
                        clientTest.webSocket("/collection/session/$sessionId/progress", request = {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }) {
                            // Read all incoming frames
                            for (frame in incoming) {
                                if (frame is Frame.Text) {
                                    val text = frame.readText()
                                    val progress = apiJsonConfig.decodeFromString<StatefulCollectionProgress>(text)
                                    progressUpdates.add(progress)
                                }
                            }
                        }

                        // Verify we received progress frames
                        progressUpdates.isNotEmpty() shouldBe true
                        // The last progress frame should have status COMPLETED
                        val finalProgress = progressUpdates.last()
                        finalProgress.status shouldBe "COMPLETED"
                        finalProgress.totalHarvested shouldBe HARVEST_COUNT
                        finalProgress.totalScraped shouldBe HARVEST_COUNT
                        finalProgress.totalSuccess shouldBe HARVEST_COUNT
                        finalProgress.isHarvestingComplete shouldBe true
                        finalProgress.canPause shouldBe false
                        finalProgress.canResume shouldBe false
                    }
                }

                Then("it should emit PAUSED progress frame and keep stream active until reaching terminal status") {
                    val pausedSessionId = "paused-session-test-id"
                    transaction(database) {
                        CollectionSessionsTable.insert {
                            it[id] = pausedSessionId
                            it[type] = CollectionType.SCRAPE
                            it[dataSource] = DataSource.BOOKS_TO_SCRAPE
                            it[searchText] = "kotlin"
                            it[status] = CollectionSessionStatus.PAUSED
                            it[pauseReason] = "Rate limit hit"
                            it[startedAt] = now().toEpochMilliseconds()
                            it[totalHarvested] = 10
                            it[totalScraped] = 5
                            it[totalSuccess] = 5
                            it[totalFailure] = 0
                            it[externalErrors] = 0
                            it[isHarvestingComplete] = false
                            it[initiatedBy] = "some-subject"
                        }
                    }

                    testApplication {
                        val clientTest = createClient {
                            install(WebSockets)
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }

                            configureContext()
                            configureScraperRouting()
                        }

                        val progressUpdates = mutableListOf<StatefulCollectionProgress>()
                        clientTest.webSocket("/collection/session/$pausedSessionId/progress", request = {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }) {
                            for (frame in incoming) {
                                if (frame is Frame.Text) {
                                    val text = frame.readText()
                                    val progress = apiJsonConfig.decodeFromString<StatefulCollectionProgress>(text)
                                    progressUpdates.add(progress)
                                    if (progress.status == "PAUSED") {
                                        // Update to COMPLETED in database to verify subsequent update and clean closure
                                        transaction(database) {
                                            CollectionSessionsTable.update({ CollectionSessionsTable.id eq pausedSessionId }) {
                                                it[status] = CollectionSessionStatus.COMPLETED
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        progressUpdates.size shouldBe EXPECTED_PAUSED_AND_COMPLETED_UPDATES
                        val firstProgress = progressUpdates.first()
                        firstProgress.status shouldBe "PAUSED"
                        firstProgress.pauseReason shouldBe "Rate limit hit"
                        firstProgress.canPause shouldBe false
                        firstProgress.canResume shouldBe true

                        val finalProgress = progressUpdates.last()
                        finalProgress.status shouldBe "COMPLETED"
                    }
                }
            }

            When("querying session pagination and filtering") {
                Then("it should return a paginated list of sessions filtered by status, type, and date range") {
                    // Pre-insert sessions to avoid asynchronous background state updates
                    transaction(database) {
                        CollectionSessionsTable.insert {
                            it[id] = "session-1"
                            it[type] = CollectionType.SCRAPE
                            it[dataSource] = DataSource.BOOKS_TO_SCRAPE
                            it[status] = CollectionSessionStatus.PENDING
                            it[startedAt] = now().toEpochMilliseconds()
                            it[endedAt] = null
                            it[totalHarvested] = 0
                            it[totalScraped] = 0
                            it[totalSuccess] = 0
                            it[totalFailure] = 0
                            it[externalErrors] = 0
                            it[initiatedBy] = "some-subject"
                        }
                        CollectionSessionsTable.insert {
                            it[id] = "session-2"
                            it[type] = CollectionType.API
                            it[dataSource] = DataSource.GOOGLE_BOOKS
                            it[status] = CollectionSessionStatus.COMPLETED
                            it[startedAt] = now().toEpochMilliseconds()
                            it[endedAt] = now().toEpochMilliseconds()
                            it[totalHarvested] = 10
                            it[totalScraped] = 10
                            it[totalSuccess] = 10
                            it[totalFailure] = 0
                            it[externalErrors] = 0
                            it[searchLabel] = "intitle"
                            it[searchValue] = "Kotlin"
                            it[initiatedBy] = "some-subject"
                        }
                    }

                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }
                            dependencies.provide<ApiBooksPageFetcher> { mockApiBooksPageFetcher }

                            configureContext()
                            configureScraperRouting()
                        }

                        // List sessions without filter
                        val listResponse = clientTest.get(Sessions(page = 0, pageSize = 10)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        listResponse shouldHaveStatus OK
                        val pagedResponse = listResponse.body<CollectionSessionsPagedResponse>()
                        pagedResponse.totalCount shouldBe 2
                        pagedResponse.items.size shouldBe 2

                        // Filter by type SCRAPE
                        val webSessionsResponse = clientTest.get(Sessions(page = 0, pageSize = 10, type = CollectionType.SCRAPE)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        webSessionsResponse shouldHaveStatus OK
                        val webPaged = webSessionsResponse.body<CollectionSessionsPagedResponse>()
                        webPaged.totalCount shouldBe 1
                        webPaged.items.first().id shouldBe "session-1"
                        webPaged.items.first().type shouldBe CollectionTypeDto.SCRAPE
                        webPaged.items.first().dataSource shouldBe DataSourceDto.BOOKS_TO_SCRAPE

                        // Filter by status "COMPLETED"
                        val completedSessionsResponse = clientTest.get(Sessions(page = 0, pageSize = 10, status = "COMPLETED")) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        completedSessionsResponse shouldHaveStatus OK
                        val completedPaged = completedSessionsResponse.body<CollectionSessionsPagedResponse>()
                        completedPaged.totalCount shouldBe 1
                        completedPaged.items.first().id shouldBe "session-2"

                        // Filter by date range (current day)
                        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
                        val dateFilteredResponse = clientTest.get(Sessions(page = 0, pageSize = 10, startDate = today, endDate = today)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        dateFilteredResponse shouldHaveStatus OK
                        val datePaged = dateFilteredResponse.body<CollectionSessionsPagedResponse>()
                        datePaged.totalCount shouldBe 2

                        // SSRF Protection: POST /collection/urls with internal or metadata URLs should be blocked
                        val ssrfResponse = clientTest.post(UrlsToScrap()) {
                            headers { append(Authorization, "Bearer $accessToken") }
                            contentType(Json)
                            setBody(UrlsToCollectRequest(urls = listOf("http://127.0.0.1:8080/internal", "http://169.254.169.254/latest")))
                        }
                        ssrfResponse shouldHaveStatus BadRequest

                        // Google Books Request Validation: blank query or blank apiKey rejected with BadRequest
                        val invalidGoogleQueryResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.API,
                                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                                    label = "subject",
                                    query = "   "
                                )
                            )
                        }
                        invalidGoogleQueryResponse shouldHaveStatus BadRequest

                        val invalidGoogleKeyResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.API,
                                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                                    label = "subject",
                                    query = "kotlin",
                                    apiKey = "   "
                                )
                            )
                        }
                        invalidGoogleKeyResponse shouldHaveStatus BadRequest

                        // Valid Google Books collection start
                        val validGoogleResponse = clientTest.post(Start()) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                            setBody(
                                BooksCollectionRequest(
                                    type = CollectionTypeDto.API,
                                    dataSource = DataSourceDto.GOOGLE_BOOKS,
                                    label = "subject",
                                    query = "kotlin"
                                )
                            )
                        }
                        validGoogleResponse shouldHaveStatus OK
                        val googleStartMap = validGoogleResponse.body<Map<String, String>>()
                        googleStartMap["sessionId"] shouldNotBe null
                    }
                }
            }

            When("an admin pauses a running session that the engine completes between the route's check and the pause") {
                Then("it answers 409 with the status the session kept, and the session stays COMPLETED") {
                    val racedSessionId = "completes-during-pause"
                    transaction(database) {
                        CollectionSessionsTable.insert {
                            it[id] = racedSessionId
                            it[type] = CollectionType.SCRAPE
                            it[dataSource] = DataSource.BOOKS_TO_SCRAPE
                            it[searchText] = "kotlin"
                            it[status] = CollectionSessionStatus.IN_PROGRESS
                            it[startedAt] = now().toEpochMilliseconds()
                            it[totalHarvested] = 3
                            it[totalScraped] = 2
                            it[totalSuccess] = 2
                            it[totalFailure] = 0
                            it[externalErrors] = 0
                            it[isHarvestingComplete] = true
                            it[initiatedBy] = "some-subject"
                        }
                    }

                    testApplication {
                        val clientTest = createClient {
                            install(ContentNegotiation) { json(apiJsonConfig) }
                            install(Resources)
                        }

                        environment {
                            config = createTestConfig(
                                serviceRole = supabaseServiceRole,
                                signingSecret = supabaseSigningSecret
                            ).apply {
                                put("postgres.url", postgresUrl)
                                put("postgres.user", "postgres")
                                put("postgres.password", "postgres")
                            }
                        }

                        application {
                            dependencies.provide<Database> { database }
                            dependencies.provide<TokenRevocationChecker> { TokenRevocationChecker { false } }
                            dependencies.provide<SearchCatalogHarvester>("books-to-scrape") { mockBookUrlHarvester }
                            dependencies.provide<ScopedUrlToScrapedItemConverter>("books-to-scrape") { mockScopedConverter }
                            dependencies.provide<CollectedBookStorer>("scrap") { mockCollectedBookStorer }
                            dependencies.provide<CollectedBookStorer>("api") { mockCollectedBookStorer }
                            // The real pause on the real repository, with the engine completing the session just before it:
                            // after the route's canPause check.
                            dependencies.provide<PauseCollectionUseCase> {
                                val repository = resolve<CollectionSessionRepository>()
                                val observer = resolve<ScrapingEngineObserver>()
                                val leases = resolve<ActiveSessionLeaseRepository>()
                                PauseCollectionUseCase { sessionId ->
                                    transaction(database) {
                                        CollectionSessionsTable.update({ CollectionSessionsTable.id eq sessionId }) {
                                            it[CollectionSessionsTable.status] = CollectionSessionStatus.COMPLETED
                                        }
                                    }
                                    pauseStatefulScraping(
                                        sessionId = sessionId,
                                        sessionRepository = repository,
                                        scrapingEngineObserver = observer,
                                        leaseRevoker = leases
                                    )
                                }
                            }

                            configureContext()
                            configureScraperRouting()
                        }

                        val pauseResponse = clientTest.post(Pause(sessionId = racedSessionId)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }
                        pauseResponse shouldHaveStatus Conflict
                        pauseResponse.body<Map<String, String>>()["status"] shouldBe "COMPLETED"

                        val after = clientTest.get(Status(sessionId = racedSessionId)) {
                            headers { append(Authorization, "Bearer $accessToken") }
                        }.body<CollectionSessionResponse>()
                        after.status shouldBe "COMPLETED"
                        after.canResume shouldBe false
                    }
                }
            }
        }
    }
}

/** Reads with [read] every [WAIT_POLL_MS] until [done] holds or [POLL_BUDGET_SECONDS] have passed; returns the last read. */
private suspend fun <T> pollUntil(read: suspend () -> T, done: (T) -> Boolean): T {
    val deadline = TimeSource.Monotonic.markNow() + POLL_BUDGET_SECONDS.seconds
    var last = read()
    while (!done(last) && deadline.hasNotPassedNow()) {
        delay(WAIT_POLL_MS.milliseconds)
        last = read()
    }
    return last
}
