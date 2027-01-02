package org.opira.book.adapters.inbound.routers

import io.kotest.assertions.ktor.client.shouldHaveStatus
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpStatusCode.Companion.BadRequest
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBooksPaginatedSearcher
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.bookapi.application.adapters.inbound.book.service.BookSearchService
import org.opira.bookapi.application.adapters.inbound.configureBookSearchRouting
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFacets
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.book.dtos.BookSearchResponse
import org.opira.common.adapters.outbound.book.dtos.FacetBucketDto
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookSearchRouting.Books
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val TOO_LONG = 201
private const val TOO_MANY = 11

private fun book(
    isbn: String,
    title: String,
    source: BookSource,
    language: String,
    published: String,
    categories: List<String>,
    author: String,
) = BookEntity(
    isbn = isbn,
    title = title,
    coverImage = "http://example.com/$isbn.jpg",
    description = "About $title",
    categories = categories,
    authors = listOf(author),
    id = isbn,
    publishedDate = published,
    language = language,
    source = source,
)

class BookFacetedSearchRoutingTest : BehaviorSpec() {
    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(mongoDBContainer))

        val connectionString = "mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(MONGO_PORT)}"
        val mongoClient = createMongoClient(connectionString)
        val database = createMongoDatabase(connectionString, "test-db-faceted-routing")
        val repository = MongoValidatedBookRepository(database)
        val facets = MongoBookFacets(database)

        val sampleBooks = listOf(
            book("2000000001", "Kotlin Programming", BookSource.Scrap, "English", "2023-01-15", listOf("Programming", "Kotlin"), "John Doe"),
            book("2000000002", "Java Programming", BookSource.Scrap, "eng", "2022-11-05", listOf("Programming", "Java"), "Bob Johnson"),
            book("2000000003", "Advanced Kotlin", BookSource.Api, "en", "Jun 20, 2023", listOf("programming", "Kotlin"), "Jane Smith"),
            book("2000000004", "Livre Kotlin", BookSource.Scrap, "fr", "2019", listOf("Programmation"), "Jean Dupont"),
        )

        fun withSearchApp(test: suspend (HttpClient) -> Unit) = testApplication {
            environment {
                config = createTestConfig(connectionString, supabaseServiceRole, supabaseSigningSecret)
            }
            application {
                dependencies.provide<MongoValidatedBookRepository> { repository }
                dependencies.provide {
                    BookSearchService(
                        booksPaginatedSearcher = repository::findBooksBySearchTerm,
                        erroneousBooksPaginatedSearcher = ErroneousBooksPaginatedSearcher { _ ->
                            ErroneousBookResult(emptyList(), 0, 10, 0, 0, hasNext = false, hasPrevious = false)
                        },
                        bookDetailsFetcher = { null },
                        erroneousBookDetailsFetcher = { null },
                        bookFacetsFetcher = facets::fetchFacets,
                    )
                }
                configureHTTPConf()
                configureAuth()
                configureBookSearchRouting()
            }
            test(createHttpClientForTesting())
        }

        suspend fun HttpClient.search(request: Books): BookSearchResponse {
            val response = get(request) { contentType(Json) }
            response shouldHaveStatus OK
            return response.body<BookSearchResponse>()
        }

        beforeSpec {
            repository.deleteAll()
            repository.saveBooks(sampleBooks)
        }

        afterSpec { mongoClient.close() }

        Given("GET /search/books with filters") {
            When("a language is given in any of its spellings") {
                Then("every book in that language is returned") {
                    withSearchApp { client ->
                        val body = client.search(Books(language = listOf("en")))
                        body.items.map { it.title } shouldContainExactlyInAnyOrder
                            listOf("Kotlin Programming", "Java Programming", "Advanced Kotlin")
                        body.totalCount shouldBe 3
                        client.search(Books(language = listOf("English"))).totalCount shouldBe 3
                    }
                }
            }

            When("several categories, an author or a range of years are given") {
                Then("they narrow the search: any-of inside a kind, all-of across kinds") {
                    withSearchApp { client ->
                        client.search(Books(category = listOf("kotlin"))).items.map { it.title } shouldContainExactlyInAnyOrder
                            listOf("Kotlin Programming", "Advanced Kotlin")
                        client.search(Books(category = listOf("Java", "Programmation"))).totalCount shouldBe 2
                        client.search(Books(author = listOf("Jane Smith"))).items.map { it.title } shouldBe listOf("Advanced Kotlin")
                        client.search(Books(yearFrom = 2022, yearTo = 2023)).totalCount shouldBe 3
                        client.search(Books(language = listOf("en"), category = listOf("java"), yearFrom = 2020))
                            .items.map { it.title } shouldBe listOf("Java Programming")
                    }
                }
            }

            When("no filter and no facets are asked") {
                Then("the answer is what it was before: no facets and, for a text search, no cursor") {
                    withSearchApp { client ->
                        val body = client.search(Books(searchTerm = "Kotlin"))
                        body.totalCount shouldBe 3
                        body.facets.shouldBeNull()
                        body.nextCursor.shouldBeNull()
                    }
                }
            }
        }

        Given("GET /search/books?facets=true") {
            When("a language is chosen") {
                Then("the facets count the other languages as well, and narrow the rest") {
                    withSearchApp { client ->
                        val body = client.search(Books(language = listOf("fr"), facets = true))
                        body.items.map { it.title } shouldBe listOf("Livre Kotlin")

                        val facets = body.facets.shouldNotBeNull()
                        facets.languages shouldBe listOf(FacetBucketDto("en", 3), FacetBucketDto("fr", 1))
                        facets.decades shouldBe listOf(FacetBucketDto("2010", 1, "2010s"))
                        facets.categories shouldBe listOf(FacetBucketDto("programmation", 1, "Programmation"))
                        facets.authors shouldBe listOf(FacetBucketDto("Jean Dupont", 1))
                    }
                }
            }

            When("a text search is made") {
                Then("the facets count only the books it matches, and the page is the same as without them") {
                    withSearchApp { client ->
                        val plain = client.search(Books(searchTerm = "Java"))
                        val faceted = client.search(Books(searchTerm = "Java", facets = true))
                        faceted.copy(facets = null) shouldBe plain
                        faceted.facets.shouldNotBeNull().languages shouldBe listOf(FacetBucketDto("en", 1))
                    }
                }
            }
        }

        Given("GET /search/books as a listing") {
            When("it is read page by page with the cursor") {
                Then("the pages follow each other without repeat or gap, and the last has no cursor") {
                    withSearchApp { client ->
                        val seen = mutableListOf<String>()
                        var cursor: String? = null
                        do {
                            val page = client.search(Books(pageSize = 3, afterId = cursor))
                            seen += page.items.map { it.id }
                            cursor = page.nextCursor
                        } while (cursor != null)

                        seen shouldHaveSize sampleBooks.size
                        seen.toSet() shouldHaveSize sampleBooks.size
                    }
                }
            }
        }

        Given("GET /search/books with a parameter that is out of bounds") {
            val rejected = mapOf(
                "an unknown language" to Books(language = listOf("Klingon")),
                "a blank category" to Books(category = listOf("  ")),
                "a page size of zero" to Books(pageSize = 0),
                "a page size over the limit" to Books(pageSize = 101),
                "a negative page" to Books(page = -1),
                "a year range that is backwards" to Books(yearFrom = 2000, yearTo = 1990),
                "a year of zero" to Books(yearFrom = 0),
                "a cursor that is not an id" to Books(afterId = "not-an-id"),
                "a cursor with a search term" to Books(searchTerm = "Kotlin", afterId = "0123456789abcdef01234567"),
                "a search term that is too long" to Books(searchTerm = "x".repeat(TOO_LONG)),
                "too many values of one filter" to Books(author = List(TOO_MANY) { "Author $it" }),
            )

            rejected.forEach { (what, request) ->
                When("the request has $what") {
                    Then("it is a client error and the database is not asked") {
                        withSearchApp { client ->
                            val response = client.get(request) { contentType(Json) }
                            response shouldHaveStatus BadRequest
                            response.bodyAsText() shouldNotContain "Klingon"
                        }
                    }
                }
            }
        }
    }
}
