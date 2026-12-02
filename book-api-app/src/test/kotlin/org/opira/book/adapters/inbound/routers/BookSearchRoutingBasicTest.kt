package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource.Scrap
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.configureBookSearchRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.BookSummaryDto
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookSearchRouting.Books
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class BookSearchRoutingBasicTest : BehaviorSpec() {

    init {
        // Create enriched test data with diverse scenarios
        val kotlinBooks = listOf(
            BookEntity(
                title = "Kotlin Programming",
                price = 29.99f,
                coverImage = "http://example.com/kotlin-cover.jpg",
                categories = listOf("Programming", "Kotlin"),
                description = "A comprehensive guide to Kotlin programming",
                isbn = "9781234567890",
                authors = listOf("John Doe", "Jane Smith"),
                id = "1",
                publishedDate = "2023-01-15",
                pageCount = 450,
                language = "English",
                previewLink = "http://example.com/preview/kotlin-programming",
                source = Scrap
            ),
            BookEntity(
                title = "Advanced Kotlin",
                price = 39.99f,
                coverImage = "http://example.com/advanced-kotlin-cover.jpg",
                categories = listOf("Programming", "Kotlin", "Advanced"),
                description = "Take your Kotlin skills to the next level",
                isbn = "9780987654321",
                authors = listOf("Jane Smith"),
                id = "2",
                publishedDate = "2023-06-20",
                pageCount = 520,
                language = "English",
                previewLink = "http://example.com/preview/advanced-kotlin",
                source = Scrap
            ),
            BookEntity(
                title = "Kotlin Coroutines",
                price = 45.50f,
                coverImage = "http://example.com/kotlin-coroutines.jpg",
                categories = listOf("Programming", "Kotlin", "Concurrency"),
                description = "Master asynchronous programming with Kotlin coroutines",
                isbn = "9781111222333",
                authors = listOf("Alice Cooper", "Bob Wilson"),
                id = "kotlin-coroutines",
                publishedDate = "2023-09-10",
                pageCount = 380,
                language = "English",
                previewLink = "http://example.com/preview/kotlin-coroutines",
                source = Scrap
            )
        )

        val javaBooks = listOf(
            BookEntity(
                title = "Java Programming",
                price = 24.99f,
                coverImage = "http://example.com/java-cover.jpg",
                categories = listOf("Programming", "Java"),
                description = "Learn Java programming from scratch",
                isbn = "9785432167890",
                authors = listOf("Bob Johnson"),
                id = "3",
                publishedDate = "2022-11-05",
                pageCount = 650,
                language = "English",
                previewLink = "http://example.com/preview/java-programming",
                source = Scrap
            ),
            BookEntity(
                title = "Spring Boot in Action",
                price = 55.00f,
                coverImage = "http://example.com/spring-boot.jpg",
                categories = listOf("Programming", "Java", "Spring", "Web Development"),
                description = "Build microservices with Spring Boot framework",
                isbn = "9784444555666",
                authors = listOf("Craig Walls"),
                id = "spring-boot-action",
                publishedDate = "2023-03-12",
                pageCount = 720,
                language = "English",
                previewLink = "http://example.com/preview/spring-boot-action",
                source = Scrap
            )
        )

        // Books with edge cases and special scenarios
        val edgeCaseBooks = listOf(
            // Book with null/empty optional fields (but now with filled optional fields)
            BookEntity(
                title = "Minimalist Programming",
                price = null,
                coverImage = "",
                categories = emptyList(),
                description = "",
                isbn = "",
                authors = emptyList(),
                id = "minimalist",
                publishedDate = "2023-12-01",
                pageCount = 150,
                language = "English",
                previewLink = "http://example.com/preview/minimalist-programming",
                source = Scrap
            ),
            // Book with special characters and unicode
            BookEntity(
                title = "Programación en Español: C++ & Java™",
                price = 35.75f,
                coverImage = "http://example.com/español-cover.jpg",
                categories = listOf("Programación", "C++", "Java", "Español"),
                description = "Aprende programación en español con símbolos especiales: @#$%^&*()",
                isbn = "978-84-9999-888-7",
                authors = listOf("José María García-López", "María José Rodríguez"),
                id = "spanish-programming",
                publishedDate = "2023-07-18",
                pageCount = 425,
                language = "Spanish",
                previewLink = "http://example.com/preview/programacion-español",
                source = Scrap
            ),
            // Book with very long content
            BookEntity(
                title = "The Complete Encyclopedia of Software Engineering: A Comprehensive Guide to Modern Development Practices, Methodologies, and Technologies",
                price = 199.99f,
                coverImage = "http://example.com/very-long-url-that-might-cause-issues-in-some-systems.jpg",
                categories = listOf(
                    "Software Engineering",
                    "Computer Science",
                    "Programming",
                    "Architecture",
                    "Design Patterns",
                    "Testing",
                    "DevOps",
                    "Agile",
                    "Scrum"
                ),
                description = "This is an extremely comprehensive book that covers every aspect of software engineering from basic programming concepts to advanced architectural patterns. It includes detailed explanations of various methodologies, best practices,and real-world case studies that span multiple industries and technologies.",
                isbn = "9789999888777666",
                authors = listOf("Dr. Software Engineer", "Prof. Code Architect", "Senior Developer Expert"),
                id = "comprehensive-software-engineering",
                publishedDate = "2023-04-25",
                pageCount = 1250,
                language = "English",
                previewLink = "http://example.com/preview/comprehensive-software-engineering",
                source = Scrap
            ),
            // Book with numeric and special characters in title
            BookEntity(
                title = "C# 12.0 & .NET 8.0: 2024 Edition",
                price = 49.99f,
                coverImage = "http://example.com/csharp-dotnet.jpg",
                categories = listOf("Programming", "C#", ".NET", "Microsoft"),
                description = "Learn C# 12.0 and .NET 8.0 features",
                isbn = "9781234567891",
                authors = listOf("Microsoft Expert"),
                id = "csharp-dotnet-2024",
                publishedDate = "2024-01-15",
                pageCount = 580,
                language = "English",
                previewLink = "http://example.com/preview/csharp-dotnet-2024",
                source = Scrap
            ),
            // Free book
            BookEntity(
                title = "Open Source Guide",
                price = 0.0f,
                coverImage = "http://example.com/opensource.jpg",
                categories = listOf("Open Source", "Programming", "Community"),
                description = "A free guide to open source development",
                isbn = "9780000000000",
                authors = listOf("Community Contributors"),
                id = "opensource-guide",
                publishedDate = "2023-10-30",
                pageCount = 280,
                language = "English",
                previewLink = "http://example.com/preview/opensource-guide",
                source = Scrap
            )
        )

        val allBooks = kotlinBooks + javaBooks + edgeCaseBooks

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
        val mongoValidatedBookRepository = MongoValidatedBookRepository(mongoDatabase)

        beforeEach {
            mongoValidatedBookRepository.saveBooks(allBooks)
        }

        afterEach {
            // Clean up the database after each test
            mongoValidatedBookRepository.deleteAll()
        }

        Given("search books endpoint") {
            When("searching with a matching term") {
                Then("it should return books matching the search term") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        val response = client.get(Books(searchTerm = "Kotlin")) {
                            contentType(Json)
                        }

                        response shouldHaveStatus OK
                        val bookSearchResponse = response.body<BookSearchResponse>()

                        bookSearchResponse.items.size shouldBe 3
                        bookSearchResponse.totalCount shouldBe 3

                        val firstBook = bookSearchResponse.items.find { it.title == "Kotlin Programming" }
                        firstBook.shouldBeInstanceOf<BookSummaryDto>()
                        firstBook.categories shouldBe listOf("Programming", "Kotlin")
                        firstBook.isbn shouldBe "9781234567890"
                        firstBook.authors shouldBe listOf("John Doe", "Jane Smith")
                        // Stored as "English" by the fixture; the list sends the ISO 639-1 code.
                        firstBook.language shouldBe "en"
                    }
                }
            }

            When("searching with a non-matching search term") {
                Then("it should return empty results") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()
                        val response = client.get(Books(searchTerm = "Python")) {
                            contentType(Json)
                        }

                        response shouldHaveStatus OK
                        val bookSearchResponse = response.body<BookSearchResponse>()

                        bookSearchResponse.items.size shouldBe 0
                        bookSearchResponse.totalCount shouldBe 0
                    }
                }
            }

            When("requesting paginated search results") {
                Then("it should handle pagination correctly") {
                    val moreBooks = (1..20).map { i ->
                        BookEntity(
                            title = "PaginationTestBook $i",
                            price = 10.0f + i,
                            coverImage = "http://example.com/book-$i-cover.jpg",
                            categories = listOf("PaginationTest"),
                            description = "PaginationTestBook description $i",
                            isbn = "978000000000$i",
                            authors = listOf("PaginationTest Author"),
                            id = "pagination-test-$i",
                            publishedDate = "2023-${String.format("%02d", (i % 12) + 1)}-${
                                String.format(
                                    "%02d",
                                    (i % 28) + 1
                                )
                            }",
                            pageCount = 200 + (i * 10),
                            language = "English",
                            previewLink = "http://example.com/preview/pagination-test-$i",
                            source = Scrap
                        )
                    }
                    mongoValidatedBookRepository.saveBooks(moreBooks)

                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        // Test first page
                        val response1 = client.get(Books(searchTerm = "PaginationTestBook")) {
                            contentType(Json)
                        }

                        response1 shouldHaveStatus OK
                        val bookSearchResponse1 = response1.body<BookSearchResponse>()

                        bookSearchResponse1.items.size shouldBe 10
                        bookSearchResponse1.currentPage shouldBe 0
                        bookSearchResponse1.pageSize shouldBe 10
                        bookSearchResponse1.hasNext shouldBe true
                        bookSearchResponse1.hasPrevious shouldBe false

                        // Test second page
                        val response2 = client.get(Books(searchTerm = "PaginationTestBook", page = 1)) {
                            contentType(Json)
                        }

                        response2 shouldHaveStatus OK
                        val bookSearchResponse2 = response2.body<BookSearchResponse>()

                        bookSearchResponse2.items.size shouldBe 10
                        bookSearchResponse2.currentPage shouldBe 1
                        bookSearchResponse2.pageSize shouldBe 10
                        bookSearchResponse2.hasNext shouldBe false
                        bookSearchResponse2.hasPrevious shouldBe true
                    }
                }
            }

            When("searching with an empty search term") {
                Then("it should return all books") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()
                        val response = client.get(Books()) {
                            contentType(Json)
                        }

                        response shouldHaveStatus OK
                        val bookSearchResponse = response.body<BookSearchResponse>()

                        bookSearchResponse.items.size shouldBe bookSearchResponse.pageSize
                            .coerceAtMost(bookSearchResponse.totalCount.toInt())
                        bookSearchResponse.totalCount shouldBe 10
                    }
                }
            }

            When("performing text search across multiple fields") {
                Then("it should match words in title and description") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        // Test search by word in title
                        val response1 = client.get(Books(searchTerm = "Encyclopedia")) {
                            contentType(Json)
                        }

                        response1 shouldHaveStatus OK
                        val bookSearchResponse1 = response1.body<BookSearchResponse>()
                        bookSearchResponse1.items.size shouldBe 1
                        bookSearchResponse1.items[0].title shouldBe "The Complete Encyclopedia of Software Engineering: A Comprehensive Guide to Modern Development Practices, Methodologies, and Technologies"

                        // Test search by word in description
                        val response2 = client.get(Books(searchTerm = "microservices")) {
                            contentType(Json)
                        }

                        response2 shouldHaveStatus OK
                        val bookSearchResponse2 = response2.body<BookSearchResponse>()
                        bookSearchResponse2.items.size shouldBe 1
                        bookSearchResponse2.items[0].title shouldBe "Spring Boot in Action"
                    }
                }
            }

            When("performing case-insensitive search") {
                Then("it should match regardless of casing") {
                    testApplication {
                        environment {
                            config = createTestConfig(mongoConnectionString, supabaseServiceRole, supabaseSigningSecret)
                        }
                        application {
                            dependencies.provide<MongoValidatedBookRepository> { mongoValidatedBookRepository }
                            dependencies.provide {
                                BookSearchService(
                                    booksPaginatedSearcher = mongoValidatedBookRepository::findBooksBySearchTerm,
                                    erroneousBooksPaginatedSearcher = { _: BookSearchQuery ->
                                        ErroneousBookResult(
                                            erroneousBooks = emptyList(),
                                            currentPage = 0,
                                            pageSize = 10,
                                            totalCount = 0,
                                            totalPages = 0,
                                            hasNext = false,
                                            hasPrevious = false
                                        )
                                    },
                                    bookDetailsFetcher = { null },
                                    erroneousBookDetailsFetcher = { null }
                                )
                            }
                            configureHTTPConf()
                            configureAuth()
                            configureBookSearchRouting()
                        }
                        val client = createHttpClientForTesting()

                        // Test lowercase search for uppercase content
                        val response1 = client.get(Books(searchTerm = "kotlin")) {
                            contentType(Json)
                        }

                        response1 shouldHaveStatus OK
                        val bookSearchResponse1 = response1.body<BookSearchResponse>()
                        bookSearchResponse1.items.size shouldBe 3 // All 3 Kotlin books

                        // Test uppercase search for lowercase content
                        val response2 = client.get(Books(searchTerm = "JAVA")) {
                            contentType(Json)
                        }

                        response2 shouldHaveStatus OK
                        val bookSearchResponse2 = response2.body<BookSearchResponse>()
                        bookSearchResponse2.items.size shouldBe 3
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
