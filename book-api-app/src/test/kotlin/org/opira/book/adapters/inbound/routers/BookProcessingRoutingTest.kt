package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.common.ExperimentalKotest
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.call.body
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.plugins.di.resolve
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookMerger
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.application.usecase.collection.integrateCollectedBooks
import org.opira.book.email
import org.opira.bookapi.application.adapters.inbound.configureBookProcessingRouting
import org.opira.bookapi.application.adapters.inbound.collection.service.IntegrationProcessService
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.IntegrationProcessReport
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.domain.core.SignupSuccess
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private fun mockCollectedBooksIntegrationUseCase(): CollectedBooksIntegrationUseCase =
    CollectedBooksIntegrationUseCase { books, authorsRequired ->
        integrateCollectedBooks(
            collectedBookMerger = CollectedBookMerger {},
            booksValidatorSaver = BooksValidationStorageUseCase { _, _, _ -> BooksValidationResult.ValidationSuccess(emptyList()) },
            bookErrorsSaver = BookErrorsSaver {},
            archiveCover = CoverArchiver { null },
            findCoverCopies = ArchivedCoverFinder { emptyMap() },
            books = books,
            copiedCoverSources = emptySet(),
            authorsRequired = authorsRequired
        )
    }

@OptIn(ExperimentalKotest::class)
class BookProcessingRoutingTest : BehaviorSpec() {

    init {
        // Set up a MongoDB container
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        // Get MongoDB connection string
        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        // Set up MongoDB client and repositories
        val mongoClient = createMongoClient(mongoConnectionString)
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "books-db")
        val mongoScrapedBookRepository = MongoCollectedBookRepository(mongoDatabase)
        val mongoBookFailureRepository = MongoBookFailureRepository(mongoDatabase)
        val signupSuccessFn: SignupHandler = { _, _, _, _ -> SignupSuccess("09012019", email("iaikoAdryel@gmail.com")) }

        Given("scraped books integration endpoint") {
            When("posting a list of scraped books") {
                Then("it should return 200 OK with IntegrationProcessReport") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoScrapedBookRepository }
                            dependencies.provide { mongoBookFailureRepository }
                            dependencies.provide { mockCollectedBooksIntegrationUseCase() }
                            dependencies.provide {
                                IntegrationProcessService(
                                    scrapUseCase = resolve(),
                                    apiUseCase = resolve()
                                )
                            }
                            configureContext(signupHandler = signupSuccessFn)
                            configureBookProcessingRouting()
                        }
                        val client = createHttpClientForTesting()

                        val payload: List<CollectedBookDto> = listOf(
                            CollectedBookDto.ScrapedBook(
                                title = "Test Scraped Book",
                                price = "15.99",
                                cover = "http://example.com/cover.jpg",
                                category = "Fiction",
                                detailUrl = "http://example.com/book",
                                description = "A test book description",
                                isbn = "1234567890",
                                id = "scraped-1"
                            )
                        )

                        val response = client.post("/process/collected-books?source=SCRAP") {
                            contentType(Json)
                            setBody(payload)
                            headers {
                                append(Authorization, "Bearer $accessToken")
                            }
                        }

                        response shouldHaveStatus OK
                        response.body<IntegrationProcessReport>().shouldBeInstanceOf<IntegrationProcessReport>()
                    }
                }
            }
        }

        // Clean up MongoDB client
        afterSpec {
            mongoClient.close()
        }
    }
}
