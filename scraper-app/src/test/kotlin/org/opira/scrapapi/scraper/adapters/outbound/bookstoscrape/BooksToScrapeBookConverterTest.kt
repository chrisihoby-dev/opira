package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import arrow.resilience.Schedule
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.RouteInfos

private const val BOOK_URL = "https://books.toscrape.com/catalogue/sharp-objects_997/index.html"
private const val RETRIES = 2L

private val bookPage = File("src/test/resources/bookstoscrape/book-sharp-objects.html").readText()

/** Answers every request with [status] (and the saved book page when it is 200), counting the calls. */
private class FakeBookSite(private val status: HttpStatusCode) {
    var calls = 0
        private set
    val client = HttpClient(MockEngine {
        calls++
        if (status == HttpStatusCode.OK) {
            respond(bookPage, status, headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        } else {
            respond("", status)
        }
    })

    suspend fun read(url: String = BOOK_URL): CollectedBookInfos {
        val convert = createBooksToScrapeScopedUrlConverter(
            httpClient = client,
            circuitBreaker = createDefaultBooksToScrapeCircuitBreaker(),
            retryScheduleFactory = { Schedule.recurs<Throwable>(RETRIES) },
        )
        return convert { converter -> listOf(converter(RouteInfos.UrlInfosRoute(url))) }.single()
    }
}

class BooksToScrapeBookConverterTest : BehaviorSpec({

    Given("the page of a book") {
        When("it is read") {
            val book = FakeBookSite(HttpStatusCode.OK).read().shouldBeInstanceOf<CollectedBook>().bookInfo

            Then("title, category, cover and description come from the page, with an absolute cover address") {
                book.title shouldBe "Sharp Objects"
                book.category shouldBe "Mystery"
                book.cover!! shouldStartWith "https://books.toscrape.com/media/cache/"
                book.description!! shouldStartWith "WICKED above her hipbone"
                book.detailUrl shouldBe BOOK_URL
            }

            Then("what the site does not give stays empty, so the record goes to the triage; the random price is left out") {
                book.isbn shouldBe null
                book.authors shouldBe null
                book.publishedDate shouldBe null
                book.language shouldBe null
                book.price shouldBe null
            }
        }
    }

    Given("a site that refuses or fails") {
        When("it answers 403") {
            Then("the page is an access refusal, retried later") {
                FakeBookSite(HttpStatusCode.Forbidden).read().shouldBeInstanceOf<AccessRefusedError>()
            }
        }

        When("it answers 404") {
            Then("the page is a page error") {
                FakeBookSite(HttpStatusCode.NotFound).read().shouldBeInstanceOf<BookPageError>()
            }
        }

        When("it keeps answering 503") {
            val site = FakeBookSite(HttpStatusCode.ServiceUnavailable)
            val result = site.read()

            Then("the call is retried, then the page is a page error") {
                site.calls shouldBe RETRIES.toInt() + 1
                result.shouldBeInstanceOf<BookPageError>()
            }
        }
    }

    Given("an address that points inside the network") {
        When("it is read") {
            val site = FakeBookSite(HttpStatusCode.OK)
            val result = site.read("http://127.0.0.1/catalogue/x/index.html")

            Then("it is refused before any request") {
                result.shouldBeInstanceOf<BookPageError>()
                site.calls shouldBe 0
            }
        }
    }
})
