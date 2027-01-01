package org.opira.scrapapi.scraper.infrastructure.config

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import java.net.InetAddress
import java.net.InetSocketAddress
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.domain.model.book.scraped.DataSource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

private const val POSTGRES_PORT = 5432

/** The name the service gives to PostgreSQL here, to count its connections and not those of the test. */
private const val SERVICE = "stopped-service"

private val QUESTIONS = listOf(
    ApiFetchQuery.LabelValueIndexedQuery(DataSource.GOOGLE_BOOKS, searchLabel = "subject", searchValue = "novel", pageIndex = 0),
    ApiFetchQuery.SimpleIndexedQuery(DataSource.GUTENBERG, query = "austen", pageIndex = 0),
    ApiFetchQuery.SimpleIndexedQuery(DataSource.CROSSREF, query = "austen", pageIndex = 0),
)

private val CLOSING_WAIT = 5.seconds
private val ANSWER_WAIT = 3.seconds

class ClosedAtStopTest : BehaviorSpec({

    val postgres = GenericContainer(DockerImageName.parse("postgres:15-alpine"))
        .withExposedPorts(POSTGRES_PORT)
        .withEnv("POSTGRES_PASSWORD", "postgres")
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2))
    install(TestContainerProjectExtension(postgres))
    val postgresUrl = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(POSTGRES_PORT)}/postgres"

    fun openConnections(): Int = DriverManager.getConnection(postgresUrl, "postgres", "postgres").use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE application_name = '$SERVICE'")
                .use { rows -> if (rows.next()) rows.getInt(1) else 0 }
        }
    }

    // Stands in for the three book APIs, and counts what each is asked.
    val requests = ConcurrentHashMap<String, Int>()
    val bookApis = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            requests.merge(exchange.requestURI.path, 1, Int::plus)
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        start()
    }
    val bookApisUrl = "http://127.0.0.1:${bookApis.address.port}"

    // Calls made outside the application, so that its stop does not cancel them.
    val outside = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    afterSpec {
        outside.cancel()
        bookApis.stop(0)
    }

    suspend fun askEach(fetchPage: ApiBooksPageFetcher) = QUESTIONS.forEach { question ->
        withTimeoutOrNull(ANSWER_WAIT) { outside.async { fetchPage(question) }.join() }
    }

    Given("the collection service, connected to its database and to the three book APIs") {
        val whileRunning = mutableListOf<Int>()
        val fetchers = mutableListOf<ApiBooksPageFetcher>()
        testApplication {
            application {
                configureScraperContext(
                    AppConfig(
                        appBaseUrl = "",
                        supabaseUrl = "http://127.0.0.1:9",
                        supabaseKey = "key",
                        scraperMail = "scraper@example.com",
                        scraperPassword = "password",
                        postgresUrl = "$postgresUrl?ApplicationName=$SERVICE",
                        postgresUser = "postgres",
                        postgresPassword = "postgres",
                        webApiHost = "127.0.0.1",
                        webApiPort = "9",
                        googleBookApiUrl = "$bookApisUrl/google",
                        googleBookApiKey = "",
                        gutendexApiUrl = "$bookApisUrl/gutendex",
                        crossrefApiUrl = "$bookApisUrl/crossref",
                        booksToScrapeUrl = "",
                    )
                )
            }
            startApplication()
            val database: Database by application.dependencies
            transaction(database) { exec("SELECT 1") }
            whileRunning += openConnections()
            val fetchPage: ApiBooksPageFetcher by application.dependencies
            askEach(fetchPage)
            fetchers += fetchPage
        }
        val askedWhileRunning = requests.toMap()

        When("it stops") {
            Then("its connections to the database are closed") {
                whileRunning.single() shouldBeGreaterThan 0
                eventually(CLOSING_WAIT) { openConnections() shouldBe 0 }
            }

            Then("its clients of the book APIs are closed: they send nothing more") {
                askedWhileRunning shouldHaveSize QUESTIONS.size
                askEach(fetchers.single())
                requests.toMap() shouldBe askedWhileRunning
            }
        }
    }
})
