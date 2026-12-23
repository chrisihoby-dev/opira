package org.opira.book.adapters.outbound.lookup

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.bookapi.application.adapters.outbound.lookup.CatalogIsbnLookup
import org.opira.bookapi.application.adapters.outbound.lookup.CompositeBookMetadataLookup
import org.opira.bookapi.application.adapters.outbound.lookup.GoogleBooksLookup
import org.opira.bookapi.application.adapters.outbound.lookup.LookupHttpException
import org.opira.bookapi.application.adapters.outbound.lookup.OpenLibraryLookup
import org.opira.bookapi.application.adapters.outbound.lookup.newLookupHttpClient

private const val API_KEY = "secret-google-key"
private const val ISBN_13 = "9780306406157"
private const val ISBN_10 = "0306406152"
private const val OTHER_ISBN_13 = "9780131103627"

private val googleBody = """
    {"items":[{"id":"vol1","volumeInfo":{
      "title":"The Great Experiment","authors":["Ann Lee"],
      "description":"<p>Hello &amp; <b>welcome</b></p><p>Second paragraph</p>",
      "industryIdentifiers":[{"type":"ISBN_10","identifier":"$ISBN_10"},{"type":"ISBN_13","identifier":"$ISBN_13"}],
      "imageLinks":{"thumbnail":"http://books.google.com/books/content?id=vol1&zoom=1&edge=curl&source=gbs_api"},
      "language":"en","publishedDate":"2008-08-01"}}]}
""".trimIndent()

private fun editionsBody(vararg entries: String) = """{"entries":[${entries.joinToString(",")}]}"""

private fun bookItem(isbn: String) = BookItem(
    id = "book-9", source = "API", title = "Stored Title", price = null, cover = "https://example.com/c.png",
    categories = emptyList(), description = "Stored description", isbn = isbn, createdAt = null, updatedAt = null,
    authors = listOf("Ann Lee"), publishedDate = "2008", pageCount = null, language = "en",
)

class BookMetadataLookupTest : BehaviorSpec({

    var script: suspend (ApplicationCall) -> Unit = {}
    val requests = mutableListOf<String>()
    var sentKey: String? = null

    val server = embeddedServer(Netty, port = 0) {
        routing {
            get("/books/v1/volumes") {
                requests += call.request.local.uri
                sentKey = call.request.headers["X-Goog-Api-Key"]
                script(call)
            }
            get("/works/{id}/editions.json") {
                requests += call.request.local.uri
                script(call)
            }
            get("/books/{id}.json") {
                requests += call.request.local.uri
                script(call)
            }
        }
    }.start(wait = false)
    val client = newLookupHttpClient()

    afterSpec {
        client.close()
        server.stop()
    }

    suspend fun baseUrl(): String = "http://localhost:${server.engine.resolvedConnectors().first().port}"

    fun respondJson(body: String, status: HttpStatusCode = HttpStatusCode.OK): suspend (ApplicationCall) -> Unit =
        { call -> call.respondText(body, ContentType.Application.Json, status) }

    suspend fun google() = GoogleBooksLookup(client, "${baseUrl()}/books/v1/volumes", API_KEY)

    suspend fun openLibrary() = OpenLibraryLookup(client, baseUrl())

    /** Runs [block] and returns the request lines the fake server saw while it ran. */
    suspend fun <T> recorded(block: suspend () -> T): Pair<List<String>, T> {
        requests.clear()
        val result = block()
        return requests.toList() to result
    }


    Given("Google Books") {
        When("the record has a valid ISBN") {
            script = respondJson(googleBody)
            val (seen, result) = recorded { google().invoke(LookupQuery("OL1W", ISBN_13, "The Great Experiment", "Ann Lee")) }

            Then("it searches by ISBN with a field mask") {
                seen.single() shouldContain "q=isbn%3A$ISBN_13"
                seen.single() shouldContain "fields="
            }

            Then("the key is sent in a header, and the address, which is traced, does not hold it") {
                sentKey shouldBe API_KEY
                seen.single() shouldNotContain API_KEY
            }

            Then("the volume becomes a candidate with ISBN-13, plain-text description and an https cover") {
                val candidate = result.candidates.single()
                candidate.source shouldBe EvidenceSource.GOOGLE_BOOKS
                candidate.reference shouldBe "vol1"
                candidate.isbn shouldBe ISBN_13
                candidate.description shouldBe "Hello & welcome\nSecond paragraph"
                candidate.cover shouldBe "https://books.google.com/books/content?id=vol1&zoom=1&source=gbs_api"
                candidate.authors shouldBe listOf("Ann Lee")
                candidate.publishedDate shouldBe "2008-08-01"
            }
        }

        When("the record has no ISBN but a title and an author with quotes in them") {
            script = respondJson("""{"items":[]}""")
            val (seen, result) = recorded { google().invoke(LookupQuery("OL1W", null, "The \"Great\" Experiment", "Ann \"Lee\"")) }

            Then("it searches by title and author, with the quotes removed so the text cannot add operators") {
                seen.single() shouldContain "intitle"
                seen.single() shouldContain "inauthor"
                seen.single() shouldNotContain "%22Great%22"
                result.candidates.shouldBeEmpty()
            }
        }

        When("the record has neither an ISBN nor an author") {
            val (seen, result) = recorded { google().invoke(LookupQuery("OL1W", null, "The Great Experiment", null)) }

            Then("nothing is sent: a title alone is never searched") {
                seen.shouldBeEmpty()
                result shouldBe LookupResult()
            }
        }

        When("Google answers 429") {
            script = respondJson("""{"error":{"code":429}}""", HttpStatusCode.TooManyRequests)

            Then("the failure carries the status and nothing from the request") {
                val failure = shouldThrow<LookupHttpException> { google().invoke(LookupQuery("OL1W", ISBN_13, null, null)) }
                failure.status shouldBe 429
                failure.message shouldNotContain API_KEY
            }
        }
    }

    Given("Open Library") {
        val older = """{"isbn_13":["$ISBN_13"],"publish_date":"May 2003"}"""
        val newer = """{"isbn_13":["$OTHER_ISBN_13"],"publish_date":"2015"}"""
        val invalid = """{"isbn_13":["9780306406158"],"publish_date":"1990"}"""
        val noIsbn = """{"publish_date":"1980"}"""
        val tenOnly = """{"isbn_10":["$ISBN_10"],"publish_date":"2010"}"""

        When("a work id is looked up and its editions have ISBNs") {
            script = respondJson(editionsBody(newer, invalid, noIsbn, older, tenOnly))
            val (seen, result) = recorded { openLibrary().invoke(LookupQuery("OL45883W", null, "T", "A")) }

            Then("the earliest edition with a valid ISBN is the candidate, matched by the book's own id") {
                seen.single() shouldContain "/works/OL45883W/editions.json"
                seen.single() shouldContain "limit=100"
                val candidate = result.candidates.single()
                candidate.isbn shouldBe ISBN_13
                candidate.publishedDate shouldBe "May 2003"
                candidate.matchedBySourceId shouldBe true
                candidate.reference shouldBe "OL45883W"
            }
        }

        When("the id is an edition id") {
            script = respondJson("""{"isbn_10":["$ISBN_10"],"publish_date":"2001"}""")
            val (seen, result) = recorded { openLibrary().invoke(LookupQuery("OL7M", null, null, null)) }

            Then("the edition is read directly and its ISBN-10 is kept") {
                seen.single() shouldContain "/books/OL7M.json"
                result.candidates.single().isbn shouldBe ISBN_10
            }
        }

        When("the record already has a valid ISBN") {
            val (seen, result) = recorded { openLibrary().invoke(LookupQuery("OL1W", ISBN_13, null, null)) }

            Then("nothing is requested: Open Library is only used to resolve a missing ISBN") {
                seen.shouldBeEmpty()
                result shouldBe LookupResult()
            }
        }

        When("the id is not an Open Library id") {
            val (seen, answers) = recorded {
                listOf(
                    openLibrary().invoke(LookupQuery("zyTCAlFPjgYC", null, null, null)),
                    openLibrary().invoke(LookupQuery("../../admin", null, null, null)),
                )
            }
            val (volumeId, traversal) = answers

            Then("nothing is requested: only ids of the strict form reach the URL") {
                seen.shouldBeEmpty()
                volumeId shouldBe LookupResult()
                traversal shouldBe LookupResult()
            }
        }

        When("a pacing hook is given") {
            script = respondJson(editionsBody(older))
            var paced = 0
            val lookup = OpenLibraryLookup(client, baseUrl()) { paced++ }
            lookup.invoke(LookupQuery("OL45883W", null, null, null))
            lookup.invoke(LookupQuery("OL7M", null, null, null))
            lookup.invoke(LookupQuery("OL1W", ISBN_13, null, null))
            lookup.invoke(LookupQuery("zyTCAlFPjgYC", null, null, null))

            Then("it runs once per request that is really made, and never for a record that is not queried") {
                paced shouldBe 2
            }
        }

        When("the work is unknown") {
            script = respondJson("{}", HttpStatusCode.NotFound)
            val result = openLibrary().invoke(LookupQuery("OL1W", null, null, null))

            Then("it is an empty answer, not a failure") {
                result shouldBe LookupResult()
            }
        }
    }

    Given("our own catalog") {
        When("a book with that ISBN exists") {
            val probes = mutableListOf<String>()
            val lookup = CatalogIsbnLookup { isbn ->
                probes += isbn
                bookItem(ISBN_13).takeIf { isbn == ISBN_13 }
            }
            val result = lookup(LookupQuery("OL1W", ISBN_10, null, null))

            Then("an ISBN-10 is also probed in its ISBN-13 form, and the record becomes a candidate") {
                probes shouldBe listOf(ISBN_10, ISBN_13)
                result.candidates.single().also {
                    it.source shouldBe EvidenceSource.CATALOG
                    it.reference shouldBe "book-9"
                    it.description shouldBe "Stored description"
                }
            }
        }

        When("the record has no valid ISBN") {
            var called = false
            val result = CatalogIsbnLookup { called = true; null }(LookupQuery("OL1W", null, "T", "A"))

            Then("the database is not queried") {
                called shouldBe false
                result shouldBe LookupResult()
            }
        }
    }

    Given("several sources asked together") {
        val query = LookupQuery("OL1W", ISBN_13, "T", "A")
        val fast = BookMetadataLookup {
            LookupResult(listOf(BookCandidate(EvidenceSource.GOOGLE_BOOKS, "fast", isbn = ISBN_13)))
        }

        When("one source is too slow") {
            val slow = BookMetadataLookup {
                delay(5.seconds)
                LookupResult()
            }
            val result = CompositeBookMetadataLookup(listOf("Fast" to fast, "Slow" to slow), timeout = 200.milliseconds)(query)

            Then("the others still answer and the slow one becomes a warning") {
                result.candidates.map { it.reference } shouldBe listOf("fast")
                result.warnings shouldBe listOf("Slow is unavailable; this proposal does not use it.")
            }
        }

        When("one source fails and the exception text contains a secret") {
            val broken = BookMetadataLookup { error("boom key=$API_KEY") }
            val http = BookMetadataLookup { throw LookupHttpException(503) }
            val result = CompositeBookMetadataLookup(listOf("Broken" to broken, "Http" to http, "Fast" to fast), timeout = 2.seconds)(query)

            Then("each failure is a warning that names the source only") {
                result.candidates.map { it.reference } shouldBe listOf("fast")
                result.warnings.size shouldBe 2
                result.warnings.joinToString() shouldNotContain API_KEY
                result.warnings.joinToString() shouldNotContain "boom"
            }
        }

        When("a source is cancelled") {
            val cancelled = BookMetadataLookup { throw CancellationException("scope cancelled") }

            Then("the cancellation is rethrown and never turned into a warning") {
                shouldThrow<CancellationException> {
                    CompositeBookMetadataLookup(listOf("Cancelled" to cancelled), timeout = 2.seconds)(query)
                }
            }
        }
    }
})
