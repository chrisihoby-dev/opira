package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.flow.toList
import org.opira.book.domain.model.book.scraped.RouteInfos
import org.opira.book.domain.model.book.scraped.ScrapingException.AccessRefusedException
import org.opira.book.domain.model.book.scraped.ScrapingException.SourceUnavailableException

private const val ROOT = "https://books.toscrape.com"
private const val MYSTERY = "$ROOT/catalogue/category/books/mystery_3"
private const val MYSTERY_FIRST_PAGE_BOOKS = 20
private const val MYSTERY_SECOND_PAGE_BOOKS = 12
private const val RESUME_ON_SECOND_PAGE = 25
private const val BOOKS_LEFT_AFTER_RESUME = 8
private const val THIRD_PAGE = 3

private fun fixture(name: String) = File("src/test/resources/bookstoscrape/$name").readText()

/** Serves the saved pages of the site; anything else answers 404. Records every requested address. */
private class FakeSite(private val status: HttpStatusCode = HttpStatusCode.OK) {
    val requested = mutableListOf<String>()
    val client = HttpClient(MockEngine { request ->
        val url = request.url.toString()
        requested += url
        val page = when (url) {
            "$ROOT/" -> "home.html"
            "$MYSTERY/index.html" -> "mystery-page-1.html"
            "$MYSTERY/page-2.html", "$ROOT/catalogue/page-1.html" -> "mystery-page-2.html"
            else -> null
        }
        when {
            status != HttpStatusCode.OK -> respond("", status)
            page == null -> respond("Not Found", HttpStatusCode.NotFound)
            else -> respond(fixture(page), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
    })
}

private suspend fun FakeSite.collect(category: String, startIndex: Int = 1): List<List<RouteInfos>> =
    createBooksToScrapeUrlFinder(httpClient = client)(ROOT, category, startIndex).toList()

class BooksToScrapeUrlFinderTest : BehaviorSpec({

    Given("the Mystery category, 32 books over two pages") {
        When("it is collected by its exact name in another letter case") {
            val site = FakeSite()
            val batches = site.collect("mystery")

            Then("each page becomes one batch of absolute book addresses, following the next link") {
                batches.map { it.size } shouldContainExactly listOf(MYSTERY_FIRST_PAGE_BOOKS, MYSTERY_SECOND_PAGE_BOOKS)
                batches.first().first() shouldBe RouteInfos.UrlInfosRoute("$ROOT/catalogue/sharp-objects_997/index.html")
                site.requested shouldContainExactly listOf("$ROOT/", "$MYSTERY/index.html", "$MYSTERY/page-2.html")
            }
        }

        When("it is collected by part of its name") {
            val batches = FakeSite().collect("Myst")

            Then("the first category containing that text is used") {
                batches.sumOf { it.size } shouldBe MYSTERY_FIRST_PAGE_BOOKS + MYSTERY_SECOND_PAGE_BOOKS
            }
        }

        When("a session resumes after 24 books") {
            val site = FakeSite()
            val batches = site.collect("Mystery", startIndex = RESUME_ON_SECOND_PAGE)

            Then("it opens the second page directly and skips the books already harvested") {
                site.requested shouldContainExactly listOf("$ROOT/", "$MYSTERY/page-2.html")
                batches shouldHaveSize 1
                batches.single() shouldHaveSize BOOKS_LEFT_AFTER_RESUME
            }
        }
    }

    Given("a category name the site does not have") {
        When("it is collected") {
            val site = FakeSite()
            val batches = site.collect("Cooking with Kotlin")

            Then("nothing is harvested, like a search without results") {
                batches.shouldBeEmpty()
                site.requested shouldContainExactly listOf("$ROOT/")
            }
        }
    }

    Given("a blank category") {
        When("it is collected") {
            val site = FakeSite()
            site.collect("  ")

            Then("the whole catalogue is walked from its first page, without looking up categories") {
                site.requested.first() shouldBe "$ROOT/catalogue/page-1.html"
            }
        }
    }

    Given("a site that refuses or fails") {
        When("it answers 403") {
            Then("the harvest stops with an access refusal") {
                shouldThrow<AccessRefusedException> { FakeSite(HttpStatusCode.Forbidden).collect("Mystery") }
            }
        }

        When("it answers 503") {
            Then("the harvest stops with an unavailable source") {
                shouldThrow<SourceUnavailableException> { FakeSite(HttpStatusCode.ServiceUnavailable).collect("Mystery") }
            }
        }
    }

    Given("the address of a listing page") {
        Then("page 1 is the first page itself, and later pages replace its file name") {
            pageUrlOf("$MYSTERY/index.html", 1) shouldBe "$MYSTERY/index.html"
            pageUrlOf("$MYSTERY/index.html", THIRD_PAGE) shouldBe "$MYSTERY/page-3.html"
            pageUrlOf("$ROOT/catalogue/page-1.html", 2) shouldBe "$ROOT/catalogue/page-2.html"
        }
    }
})
