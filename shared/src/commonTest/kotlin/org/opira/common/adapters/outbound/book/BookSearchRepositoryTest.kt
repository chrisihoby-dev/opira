package org.opira.common.adapters.outbound.book

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.common.module.searchApiJsonConfig
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private val ANSWER = """
    {
      "type": "BookSearchResult",
      "items": [
        {"id": "1", "source": "API", "title": "Dracula", "cover": null, "categories": ["Horror"], "isbn": "9780000000001",
         "authors": ["Bram Stoker"], "language": "en"}
      ],
      "currentPage": 0, "pageSize": 50, "totalCount": 1, "totalPages": 1, "hasNext": false, "hasPrevious": false,
      "nextCursor": null,
      "facets": {
        "languages": [{"value": "en", "count": 1, "label": "en"}],
        "decades": [{"value": "1890", "count": 1, "label": "1890s"}],
        "categories": [{"value": "horror", "count": 1, "label": "Horror"}],
        "authors": [{"value": "Bram Stoker", "count": 1, "label": "Bram Stoker"}]
      }
    }
""".trimIndent()

private val ANSWER_WITHOUT_FACETS = ANSWER.substringBefore("\"nextCursor\"").trimEnd().removeSuffix(",") + "}"

class BookSearchRepositoryTest : BehaviorSpec({
    fun repositoryAnswering(body: String, seen: MutableList<HttpRequestData>): BookSearchRepository {
        val engine = MockEngine { request ->
            seen += request
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = HttpClient(engine) {
            install(Resources)
            install(ContentNegotiation) { json(searchApiJsonConfig) }
        }
        return BookSearchRepository(client)
    }

    Given("a search with filters, on the first page") {
        val seen = mutableListOf<HttpRequestData>()
        val repository = repositoryAnswering(ANSWER, seen)
        val query = BookSearchQuery(
            searchTerm = "war",
            page = 0,
            pageSize = 50,
            filters = BookSearchFilters(
                languages = setOf("en", "fr"),
                categories = setOf("fiction"),
                authors = setOf("Ann Author", "Bob Writer"),
                yearFrom = 1990,
                yearTo = 1999,
            ),
        )

        When("it is sent") {
            repository.search(query)
            val params = seen.single().url.parameters

            Then("every filter value is one parameter of its own, with the years") {
                params.getAll("language") shouldContainExactly listOf("en", "fr")
                params.getAll("category") shouldContainExactly listOf("fiction")
                params.getAll("author") shouldContainExactly listOf("Ann Author", "Bob Writer")
                params["yearFrom"] shouldBe "1990"
                params["yearTo"] shouldBe "1999"
                params["searchTerm"] shouldBe "war"
            }

            Then("the counts are asked for") {
                params["facets"] shouldBe "true"
            }
        }
    }

    Given("a search with no filter") {
        val seen = mutableListOf<HttpRequestData>()
        val repository = repositoryAnswering(ANSWER, seen)

        When("it is sent") {
            repository.search(BookSearchQuery("", 0, 50))
            val params = seen.single().url.parameters

            Then("no filter parameter is sent") {
                listOf("language", "category", "author", "yearFrom", "yearTo").forEach { params.contains(it) shouldBe false }
            }
        }
    }

    Given("the scroll asks for a later page") {
        val seen = mutableListOf<HttpRequestData>()
        val repository = repositoryAnswering(ANSWER, seen)

        When("it is sent") {
            repository.search(BookSearchQuery("war", 3, 50, filters = BookSearchFilters(languages = setOf("en"))))
            val params = seen.single().url.parameters

            Then("the filters are kept, and the counts are not asked for again") {
                params.getAll("language") shouldContainExactly listOf("en")
                params["page"] shouldBe "3"
                params["facets"] shouldBe "false"
            }
        }
    }

    Given("an answer with facets") {
        val result = repositoryAnswering(ANSWER, mutableListOf()).search(BookSearchQuery("", 0, 50))

        Then("they are in the domain result, with their labels") {
            val books = result.shouldBeInstanceOf<BookResult>()
            books.books.map { it.title } shouldBe listOf("Dracula")
            books.facets shouldBe BookFacets(
                languages = listOf(FacetBucket("en", 1, "en")),
                decades = listOf(FacetBucket("1890", 1, "1890s")),
                categories = listOf(FacetBucket("horror", 1, "Horror")),
                authors = listOf(FacetBucket("Bram Stoker", 1, "Bram Stoker")),
            )
            books.nextCursor.shouldBeNull()
        }
    }

    Given("an answer without facets (the server could not compute them)") {
        val result = repositoryAnswering(ANSWER_WITHOUT_FACETS, mutableListOf()).search(BookSearchQuery("", 0, 50))

        Then("the books are there and the facets are null") {
            val books = result.shouldBeInstanceOf<BookResult>()
            books.books.size shouldBe 1
            books.facets.shouldBeNull()
        }
    }

    Given("books whose cover is a copy on the stack's storage") {
        val copy = "/storage/v1/object/public/images/books-cover/${"c".repeat(64)}.jpg"
        val link = "https://www.gutenberg.org/cache/epub/345/pg345.cover.medium.jpg"
        val listed = ANSWER.replace(""""cover": null""", """"cover": "$copy", "originalCover": "$link"""")
        val alone = """
            {"id": "1", "source": "API", "title": "Dracula", "cover": "$copy", "originalCover": "$link",
             "categories": [], "description": null, "isbn": null, "createdAt": null, "updatedAt": null, "authors": []}
        """.trimIndent()

        Then("a listing and a book read alone keep the source's link next to the copy, for the fallback") {
            val book = repositoryAnswering(listed, mutableListOf()).search(BookSearchQuery("", 0, 50))
                .shouldBeInstanceOf<BookResult>().books.single()
            (book.cover to book.originalCover) shouldBe (copy to link)
            val detail = repositoryAnswering(alone, mutableListOf()).getBookById("1").shouldNotBeNull()
            (detail.cover to detail.originalCover) shouldBe (copy to link)
        }
    }

    Given("a server that has no book under an id") {
        // What the book API sends: plain text, and a client that does not turn a 404 into an exception.
        val repository = BookSearchRepository(mockApiClient { respond("Book not found", HttpStatusCode.NotFound) })

        Then("there is no book, and it is not a failure") {
            repository.getBookById("gone").shouldBeNull()
        }
    }

    Given("a server that fails while it reads a book") {
        val repository = BookSearchRepository(
            mockApiClient { jsonAnswer("""{"error": "database"}""", HttpStatusCode.InternalServerError) },
        )

        Then("the failure is reported, never taken for a missing book") {
            shouldThrowAny { repository.getBookById("1") }
        }
    }

    Given("a result with a cursor") {
        val withCursor = ANSWER.replace(""""nextCursor": null""", """"nextCursor": "abc"""")

        Then("the cursor is kept") {
            val books = repositoryAnswering(withCursor, mutableListOf()).search(BookSearchQuery("", 0, 50))
                .shouldBeInstanceOf<BookResult>()
            books.nextCursor.shouldNotBeNull() shouldBe "abc"
        }
    }
})
