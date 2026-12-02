package org.opira.scrapapi.scraper.adapters.outbound.gutendex

import arrow.resilience.Schedule
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.io.File
import kotlinx.serialization.json.Json
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.common.utils.scrapedBookId

private const val URL = "https://gutendex.com/books/"
private const val TEXT_BOOKS_ON_PAGE = 23
private const val RETRIES = 2L
private const val SECOND_PAGE_INDEX = 1
private const val REQUEST_TIMEOUT_MS = 60_000L
private const val NEXT_PAGE_LINK = """"next":"https://gutendex.com/books/?page=2&search=austen""""

private val austenPage = File("src/test/resources/gutendex/search-austen-page-1.json").readText()

/** Answers every request with [status] (and the saved Gutendex page when it is 200), recording the requests. */
private class FakeGutendex(private val status: HttpStatusCode = HttpStatusCode.OK, private val body: String = austenPage) {
    val requested = mutableListOf<String>()
    private val client = HttpClient(MockEngine { request ->
        requested += request.url.toString()
        if (status == HttpStatusCode.OK) {
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        } else {
            respond("""{"detail":"Invalid page."}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    }) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    suspend fun fetch(query: String = "austen", pageIndex: Int = 0): ApiFetchResult =
        ResilientGutendexApiBooksPageFetcher(
            url = URL,
            httpClient = client,
            circuitBreaker = createDefaultGutendexCircuitBreaker(),
            retrySchedule = Schedule.recurs<Throwable>(RETRIES),
        )(ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.GUTENBERG, query, pageIndex))
}

class ResilientGutendexApiBooksPageFetcherTest : BehaviorSpec({

    Given("a page of Gutendex results with texts and audiobooks") {
        When("it is fetched") {
            val site = FakeGutendex()
            val books = site.fetch().shouldBeInstanceOf<ApiFetchResult.Success>().books.map { it.bookInfo }

            Then("the request asks Gutendex for public-domain books with an EPUB, on the 1-based page") {
                val request = site.requested.single()
                request shouldStartWith URL
                listOf("search=austen", "copyright=false", "mime_type=application%2Fepub", "page=1").forEach {
                    request.contains(it) shouldBe true
                }
            }

            Then("only the texts in the public domain are kept, as API books") {
                books.size shouldBe TEXT_BOOKS_ON_PAGE
                books.forEach { it.shouldBeInstanceOf<BookInfo.ApiBookInfo>() }
            }

            Then("a book carries its Gutenberg page, ebook number, author, cover, summary and download formats") {
                val pride = books.first { it.title == "Pride and Prejudice" }
                pride.detailUrl shouldBe "https://www.gutenberg.org/ebooks/1342"
                pride.id shouldBe scrapedBookId("https://www.gutenberg.org/ebooks/1342")
                pride.isbn shouldBe "1342"
                pride.authors shouldBe listOf("Jane Austen")
                pride.cover shouldBe "https://www.gutenberg.org/cache/epub/1342/pg1342.cover.medium.jpg"
                pride.description!! shouldStartWith "\"Pride and Prejudice\" by Jane Austen"
                pride.language shouldBe "en"
                pride.category shouldBe "British Literature,Classics of Literature,Novels,Romance"
                pride.downloadLinks!!.keys shouldContainExactlyInAnyOrder listOf("EPUB", "Kindle", "HTML", "Plain text")
            }

            Then("the summary is marked as automatically generated") {
                val pride = books.first { it.title == "Pride and Prejudice" }
                pride.provenance shouldContainKey MissingField.DESCRIPTION
                pride.provenance[MissingField.DESCRIPTION] shouldBe GUTENBERG_SUMMARY_PROVENANCE
            }
        }

        When("the next page is asked for") {
            val site = FakeGutendex()
            site.fetch(pageIndex = SECOND_PAGE_INDEX)

            Then("Gutendex's page number is one more than the engine's page index") {
                site.requested.single().contains("page=2") shouldBe true
            }
        }
    }

    Given("Gutendex telling whether more pages follow") {
        When("a page has a next page") {
            val result = FakeGutendex().fetch().shouldBeInstanceOf<ApiFetchResult.Success>()

            Then("it is not the last page") {
                result.isLastPage shouldBe false
            }
        }

        When("a page has no next page") {
            val result = FakeGutendex(body = austenPage.replace(NEXT_PAGE_LINK, "\"next\":null"))
                .fetch(pageIndex = SECOND_PAGE_INDEX).shouldBeInstanceOf<ApiFetchResult.Success>()

            Then("it is the last page, so the engine asks for no further one") {
                result.isLastPage shouldBe true
                result.books.isNotEmpty() shouldBe true
            }
        }
    }

    Given("a page past the last one") {
        When("Gutendex answers 404") {
            Then("the page is empty, which ends the collection") {
                FakeGutendex(HttpStatusCode.NotFound).fetch()
                    .shouldBeInstanceOf<ApiFetchResult.Success>().books.shouldBeEmpty()
            }
        }
    }

    Given("a Gutendex that refuses or fails") {
        When("it answers 403") {
            Then("the session must pause, like a rate limit") {
                FakeGutendex(HttpStatusCode.Forbidden).fetch().shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
            }
        }

        When("it answers 429 every time") {
            val site = FakeGutendex(HttpStatusCode.TooManyRequests)
            val result = site.fetch()

            Then("the request is retried, then the session must pause on a rate limit") {
                site.requested.size shouldBe RETRIES.toInt() + 1
                result.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
            }
        }

        When("it answers 503 every time") {
            Then("the session must pause on a generic error, to be resumed later") {
                FakeGutendex(HttpStatusCode.ServiceUnavailable).fetch().shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
            }
        }

        When("it does not answer in time") {
            var attempts = 0
            val silent = HttpClient(MockEngine { request ->
                attempts++
                throw HttpRequestTimeoutException(request.url.toString(), REQUEST_TIMEOUT_MS)
            })
            val result = ResilientGutendexApiBooksPageFetcher(URL, silent, retrySchedule = Schedule.recurs<Throwable>(RETRIES))(
                ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.GUTENBERG, "austen", SECOND_PAGE_INDEX),
            )

            Then("the request is retried, then the session must pause with a short, readable reason") {
                attempts shouldBe RETRIES.toInt() + 1
                result.shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>().message shouldBe "Gutendex did not answer in time"
            }
        }

        When("it answers another client error") {
            Then("only that page fails") {
                FakeGutendex(HttpStatusCode.BadRequest).fetch().shouldBeInstanceOf<ApiFetchResult.PageError>()
            }
        }
    }

    Given("author names as Gutendex writes them") {
        Then("`Last, First` becomes `First Last`, and other names stay as they are") {
            displayName("Austen, Jane") shouldBe "Jane Austen"
            displayName("Doyle, Arthur Conan") shouldBe "Arthur Conan Doyle"
            displayName("Homer") shouldBe "Homer"
        }
    }
})
