package org.opira.book.adapters.inbound.routers

import arrow.core.NonEmptyList
import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.headers
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import org.opira.book.domain.model.book.model.ValidationMessages
import io.kotest.matchers.string.shouldContain
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.outbound.book.BooksPaginatedSearcher
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.configureBookSearchRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookSearchResponse
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookSearchRouting.Books
import org.opira.common.routes.BookSearchRouting.ErroneousBooks
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName
import io.ktor.http.HttpStatusCode.Companion.NotFound
import org.opira.common.routes.BookDetail
import org.opira.common.routes.ErroneousBookDetail
import org.opira.common.adapters.outbound.book.dtos.BookDto
import org.opira.common.adapters.outbound.book.dtos.ErroneousBookDto
import org.opira.book.application.ports.outbound.book.BookDetailsFetcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBooksPaginatedSearcher

class BookSearchRoutingIntegrationTest : BehaviorSpec() {

    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        val mongoClient = createMongoClient(mongoConnectionString)
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "books-db")
        val mongoValidatedBookRepository = MongoValidatedBookRepository(mongoDatabase)
        val mongoCollectedBookRepository = MongoCollectedBookRepository(mongoDatabase)
        val mongoBookFailureRepository = MongoBookFailureRepository(mongoDatabase)
        val sampleBooks = listOf(
            BookEntity(
                source = BookSource.Scrap,
                title = "Kotlin Programming",
                price = 29.99f,
                coverImage = "http://example.com/kotlin-cover.jpg",
                categories = listOf("Programming", "Kotlin"),
                description = "A comprehensive guide to Kotlin programming",
                isbn = "9781234567890",
                authors = listOf("John Doe"),
                id = "1",
                publishedDate = "2023-01-15",
                pageCount = 450,
                language = "English",
                previewLink = "http://example.com/preview/kotlin"
            ),
            BookEntity(
                source = BookSource.Scrap,
                title = "Java Programming",
                price = 24.99f,
                coverImage = "http://example.com/java-cover.jpg",
                categories = listOf("Programming", "Java"),
                description = "Learn Java programming from scratch",
                isbn = "9785432167890",
                authors = listOf("Bob Johnson"),
                id = "2",
                publishedDate = "2022-11-05",
                pageCount = 650,
                language = "English",
                previewLink = "http://example.com/preview/java"
            ),
            BookEntity(
                source = BookSource.Scrap,
                title = "Advanced Kotlin",
                price = 39.99f,
                coverImage = "http://example.com/advanced-kotlin.jpg",
                categories = listOf("Programming", "Kotlin", "Advanced"),
                description = "Take your Kotlin skills to the next level",
                isbn = "9780987654321",
                authors = listOf("Jane Smith"),
                id = "3",
                publishedDate = "2023-06-20",
                pageCount = 520,
                language = "English",
                previewLink = "http://example.com/preview/advanced-kotlin"
            )
        )

        fun stubErroneousSearcher() = ErroneousBooksPaginatedSearcher { _ ->
            ErroneousBookResult(
                erroneousBooks = emptyList(),
                currentPage = 0,
                pageSize = 10,
                totalCount = 0,
                totalPages = 0,
                hasNext = false,
                hasPrevious = false
            )
        }

        afterSpec {
            mongoClient.close()
        }

        Given("/search/books endpoint") {
            beforeEach {
                mongoValidatedBookRepository.deleteAll()
                mongoValidatedBookRepository.saveBooks(sampleBooks)
            }

            afterEach {
                mongoValidatedBookRepository.deleteAll()
            }

            When("searching with a term that matches books") {
                Then("it should return matching books with OK status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = stubErroneousSearcher(),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(Books(searchTerm = "Kotlin")) { contentType(Json) }

                        response shouldHaveStatus OK
                        val body = response.body<BookSearchResponse>()
                        body.items shouldHaveSize 2
                        body.totalCount shouldBe 2
                    }
                }
            }

            When("searching with a term that matches no books") {
                Then("it should return empty results with OK status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {

                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = stubErroneousSearcher(),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(Books(searchTerm = "Python")) { contentType(Json) }

                        response shouldHaveStatus OK
                        val body = response.body<BookSearchResponse>()
                        body.items shouldHaveSize 0
                        body.totalCount shouldBe 0
                    }
                }
            }

            When("paginating results") {
                Then("it should respect page and pageSize parameters") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = stubErroneousSearcher(),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(Books(searchTerm = "", page = 0, pageSize = 2)) { contentType(Json) }

                        response shouldHaveStatus OK
                        val body = response.body<BookSearchResponse>()
                        body.items shouldHaveSize 2
                        body.pageSize shouldBe 2
                        body.currentPage shouldBe 0
                        body.hasNext shouldBe true
                        body.hasPrevious shouldBe false
                    }
                }
            }
        }

        Given("/search/erroneous-books endpoint") {
            beforeEach {
                mongoCollectedBookRepository.deleteAll()
                mongoBookFailureRepository.deleteAll()
            }

            afterEach {
                mongoCollectedBookRepository.deleteAll()
                mongoBookFailureRepository.deleteAll()
            }

            When("there are erroneous books with failures") {
                Then("it should return erroneous books with OK status") {
                    val collectedBooks = listOf(
                        CollectedBook(
                            BookInfo.ScrapedBookInfo(
                            id = "err-1",
                            title = "Broken Book One",
                            price = "10.00",
                            cover = "http://example.com/broken1.jpg",
                            category = "Programming",
                            description = "A book with errors",
                            isbn = "9781111111111",
                            authors = listOf("Author One"),
                            publishedDate = "2023-01-01",
                            pageCount = 100,
                            language = "en"
                        )
                        ),
                        CollectedBook(
                            BookInfo.ScrapedBookInfo(
                            id = "err-2",
                            title = "Broken Book Two",
                            price = "20.00",
                            cover = "http://example.com/broken2.jpg",
                            category = "Science",
                            description = "Another book with errors",
                            isbn = "9782222222222",
                            authors = listOf("Author Two"),
                            publishedDate = "2023-02-01",
                            pageCount = 200,
                            language = "en"
                        )
                        )
                    )
                    mongoCollectedBookRepository.saveCollectedBooks(collectedBooks)

                    val failures = listOf(
                        BookProcessFailure("err-1", NonEmptyList(DefaultBookError("Missing price"), emptyList())),
                        BookProcessFailure("err-2", NonEmptyList(DefaultBookError("Invalid ISBN"), emptyList()))
                    )
                    mongoBookFailureRepository.saveFailures(failures)

                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoCollectedBookRepository }
                            dependencies.provide { mongoBookFailureRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
                                    erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(ErroneousBooks()) {
                            contentType(Json)
                            headers {
                                append(Authorization, "Bearer $accessToken")
                            }
                        }

                        response shouldHaveStatus OK
                        val body = response.body<ErroneousBookSearchResponse>()
                        body.items shouldHaveSize 2
                        body.totalCount shouldBe 2
                        body.items.any { it.id == "err-1" && it.errors.any { err -> err.message == "Missing price" } } shouldBe true
                        body.items.any { it.id == "err-2" && it.errors.any { err -> err.message == "Invalid ISBN" } } shouldBe true
                    }
                }
            }

            When("no erroneous books exist") {
                Then("it should return empty results with OK status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoCollectedBookRepository }
                            dependencies.provide { mongoBookFailureRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
                                    erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(ErroneousBooks()) {
                            contentType(Json)
                            headers {
                                append(Authorization, "Bearer $accessToken")
                            }
                        }

                        response shouldHaveStatus OK
                        val body = response.body<ErroneousBookSearchResponse>()
                        body.items shouldHaveSize 0
                        body.totalCount shouldBe 0
                    }
                }
            }
        }

        Given("/books/{id} endpoint") {
            beforeEach {
                mongoValidatedBookRepository.deleteAll()
                mongoValidatedBookRepository.saveBooks(sampleBooks)
            }

            afterEach {
                mongoValidatedBookRepository.deleteAll()
            }

            When("a valid book ID is provided") {
                Then("it should return the book details with OK status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = stubErroneousSearcher(),
                                    bookDetailsFetcher = BookDetailsFetcher(mongoValidatedBookRepository::findBookById),
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(BookDetail(id = "9781234567890")) { contentType(Json) }

                        response shouldHaveStatus OK
                        val body = response.body<BookDto>()
                        body.isbn shouldBe "9781234567890"
                        body.title shouldBe "Kotlin Programming"
                    }
                }
            }

            When("an invalid book ID is provided") {
                Then("it should return NotFound status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = stubErroneousSearcher(),
                                    bookDetailsFetcher = BookDetailsFetcher(mongoValidatedBookRepository::findBookById),
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(BookDetail(id = "unknown-id")) { contentType(Json) }

                        response shouldHaveStatus NotFound
                    }
                }
            }
        }

        Given("/search/erroneous-books endpoint filtered by what is missing") {
            beforeEach {
                mongoCollectedBookRepository.deleteAll()
                mongoBookFailureRepository.deleteAll()
            }

            afterEach {
                mongoCollectedBookRepository.deleteAll()
                mongoBookFailureRepository.deleteAll()
            }

            suspend fun seed() {
                listOf("m-1", "m-2", "m-3").forEach { id ->
                    mongoCollectedBookRepository.saveCollectedBooks(
                        listOf(CollectedBook(BookInfo.ScrapedBookInfo(id = id, title = "Book $id")))
                    )
                }
                fun failure(id: String, vararg messages: String) =
                    BookProcessFailure(id, NonEmptyList(DefaultBookError(messages.first()), messages.drop(1).map(::DefaultBookError)))
                mongoBookFailureRepository.saveFailures(
                    listOf(
                        failure("m-1", ValidationMessages.DESCRIPTION_MISSING, ValidationMessages.ISBN_MISSING),
                        failure("m-2", ValidationMessages.DESCRIPTION_MISSING),
                        failure("m-3", ValidationMessages.AUTHORS_MISSING),
                    )
                )
            }

            suspend fun erroneousSearch(block: suspend (io.ktor.client.HttpClient) -> Unit) {
                testApplication {
                    environment {
                        config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                    }
                    application {
                        dependencies.provide { mongoCollectedBookRepository }
                        dependencies.provide { mongoBookFailureRepository }
                        dependencies.provide {
                            BookSearchService(
                                booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
                                erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
                                bookDetailsFetcher = { null },
                                erroneousBookDetailsFetcher = { null }
                            )
                        }
                        configureHTTPConf()
                        configureAuth()
                        configureBookSearchRouting()
                    }
                    block(createHttpClientForTesting())
                }
            }

            When("the records missing a description but having an ISBN are asked for") {
                Then("only those come back, each naming what it lacks") {
                    seed()
                    erroneousSearch { client ->
                        val response = client.get(ErroneousBooks(missing = listOf("description"), present = listOf("isbn"))) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus OK
                        val body = response.body<ErroneousBookSearchResponse>()
                        body.items.map { it.id } shouldBe listOf("m-2")
                        body.items.single().missingFields shouldBe listOf("description")
                        body.totalCount shouldBe 1
                    }
                }
            }

            When("a list of the next records is asked for after a given one") {
                Then("it starts after that record") {
                    seed()
                    erroneousSearch { client ->
                        val response = client.get(ErroneousBooks(afterId = "m-3")) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus OK
                        response.body<ErroneousBookSearchResponse>().items.map { it.id } shouldBe listOf("m-2", "m-1")
                    }
                }
            }

            When("a field name is not one of the mandatory fields") {
                Then("it is refused with a clear message, before any query") {
                    erroneousSearch { client ->
                        val response = client.get(ErroneousBooks(missing = listOf("description", "price"))) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus BadRequest
                        response.bodyAsText() shouldContain "Unknown field: price"
                    }
                }
            }

            When("the cursor is not a plausible id") {
                Then("it is refused") {
                    erroneousSearch { client ->
                        val response = client.get(ErroneousBooks(afterId = "x".repeat(200))) {
                            contentType(Json)
                            headers { append(Authorization, "Bearer $accessToken") }
                        }

                        response shouldHaveStatus BadRequest
                    }
                }
            }
        }

        Given("/books/erroneous/{id} endpoint") {
            beforeEach {
                mongoCollectedBookRepository.deleteAll()
                mongoBookFailureRepository.deleteAll()
            }

            afterEach {
                mongoCollectedBookRepository.deleteAll()
            }

            When("a valid erroneous book ID is provided") {
                Then("it should return the erroneous book details with OK status") {
                    val collectedBooks = listOf(
                        CollectedBook(
                            BookInfo.ScrapedBookInfo(
                            id = "err-1",
                            title = "Broken Book One",
                            price = "10.00",
                            cover = "http://example.com/broken1.jpg",
                            category = "Programming",
                            description = "A book with errors",
                            isbn = "9781111111111",
                            authors = listOf("Author One"),
                            publishedDate = "2023-01-01",
                            pageCount = 100,
                            language = "en"
                        )
                        )
                    )
                    mongoCollectedBookRepository.saveCollectedBooks(collectedBooks)

                    val failures = listOf(
                        BookProcessFailure("err-1", NonEmptyList(DefaultBookError("Missing price"), emptyList()))
                    )
                    mongoBookFailureRepository.saveFailures(failures)

                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoCollectedBookRepository }
                            dependencies.provide { mongoBookFailureRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
                                    erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(mongoCollectedBookRepository::getErroneousBookById)
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(ErroneousBookDetail(id = "err-1")) {
                            contentType(Json)
                            headers {
                                append(Authorization, "Bearer $accessToken")
                            }
                        }

                        response shouldHaveStatus OK
                        val body = response.body<ErroneousBookDto>()
                        body.id shouldBe "err-1"
                        body.errors.any { err -> err.message == "Missing price" } shouldBe true
                    }
                }
            }

            When("an invalid erroneous book ID is provided") {
                Then("it should return NotFound status") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide { mongoCollectedBookRepository }
                            dependencies.provide { mongoBookFailureRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = BooksPaginatedSearcher(mongoValidatedBookRepository::findBooksBySearchTerm),
                                    erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher(mongoCollectedBookRepository::findErroneousBooks),
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(mongoCollectedBookRepository::getErroneousBookById)
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(ErroneousBookDetail(id = "unknown-err-id")) {
                            contentType(Json)
                            headers {
                                append(Authorization, "Bearer $accessToken")
                            }
                        }

                        response shouldHaveStatus NotFound
                    }
                }
            }
        }
    }
}
