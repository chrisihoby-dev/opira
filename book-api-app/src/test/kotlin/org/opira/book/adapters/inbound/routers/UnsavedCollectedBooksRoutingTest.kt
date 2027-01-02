package org.opira.book.adapters.inbound.routers

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.common.ExperimentalKotest
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.ServiceUnavailable
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.IntegrationProcessReport
import org.opira.bookapi.application.adapters.inbound.configureBookProcessingRouting
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ISBN = "9780306406157"
private const val BROKEN_PAGE = "https://books.example.org/broken"

private val BATCH: List<CollectedBookDto> = listOf(
    CollectedBookDto.ScrapedBook(
        id = "unsaved-1",
        title = "A book",
        price = "15.99",
        cover = "https://books.example.org/cover.jpg",
        category = "Fiction",
        detailUrl = "https://books.example.org/1",
        description = "A description",
        isbn = ISBN,
        authors = listOf("Ann Author"),
    ),
    CollectedBookDto.Error(id = "unsaved-2", detailUrl = BROKEN_PAGE, errorMessage = "No title on the page"),
)

private suspend fun HttpClient.sendBatch(source: String = "SCRAP") = post("/process/collected-books?source=$source") {
    contentType(Json)
    bearerAuth(accessToken.orEmpty())
    setBody(BATCH)
}

@OptIn(ExperimentalKotest::class)
class UnsavedCollectedBooksRoutingTest : BehaviorSpec() {

    init {
        val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
        install(TestContainerProjectExtension(mongo))
        val connectionString = "mongodb://${mongo.host}:${mongo.getMappedPort(27017)}"
        val mongoClient = createMongoClient(connectionString)
        val database = mongoClient.getDatabase("books-db")

        /** While [refused], MongoDB refuses every write of a book, and of nothing else. */
        suspend fun refuseBooks(refused: Boolean) {
            val rule = if (refused) Document("neverSet", Document("\$exists", true)) else Document()
            database.runCommand(Document("collMod", "books").append("validator", rule))
        }

        suspend fun savedBooks() = database.getCollection<Document>("books").countDocuments(eq("isbn", ISBN))
        suspend fun failureRows() = database.getCollection<Document>("book-failures").countDocuments(exists("_id"))

        Given("a batch of one valid book and one failed page, sent by the collection service") {
            When("the database refuses the book, then accepts it when the batch is sent again") {
                testApplication {
                    environment {
                        config = createTestConfig(connectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        configureContext(signupHandler = { _, _, _, _ -> SignupSuccess("id", email("a@example.org")) })
                        configureBookProcessingRouting()
                    }
                    val client = createHttpClientForTesting()
                    startApplication()

                    refuseBooks(true)
                    val refused = client.sendBatch()
                    val rowsAfterRefusal = failureRows()
                    val booksAfterRefusal = savedBooks()
                    refuseBooks(false)
                    val accepted = client.sendBatch()

                    Then("the first answer is a 503 that says to send the batch again, and nothing is recorded as done or failed") {
                        refused shouldHaveStatus ServiceUnavailable
                        refused.body<ApiError>() shouldBe
                            ApiError(ServiceUnavailable.value, listOf("The books could not be saved. Send the batch again."))
                        booksAfterRefusal shouldBe 0
                        rowsAfterRefusal shouldBe 0
                    }

                    Then("the second one saves the book and records the failed page once") {
                        accepted shouldHaveStatus OK
                        accepted.body<IntegrationProcessReport>() shouldBe IntegrationProcessReport(
                            bookProcessedCount = 2,
                            bookProcessSuccessCount = 1,
                            externalErrorsCount = 1,
                        )
                        savedBooks() shouldBe 1
                        failureRows() shouldBe 1
                    }

                    client.sendBatch(source = "API")
                    val sources = database.getCollection<Document>("book-failures").find().map { it.getString("source") }.toList()

                    Then("a failed page is recorded under the source that its batch names") {
                        sources.toSet() shouldBe setOf("SCRAP", "API")
                    }
                }
            }
        }

        afterSpec { mongoClient.close() }
    }
}
