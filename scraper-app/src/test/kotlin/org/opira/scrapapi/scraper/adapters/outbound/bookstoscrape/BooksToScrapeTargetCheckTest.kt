package org.opira.scrapapi.scraper.adapters.outbound.bookstoscrape

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.domain.model.book.scraped.DataSource

private const val SITE = "https://books.toscrape.com"

/** Serves the saved home page (with the category menu), or answers [status]; records the requests. */
private class FakeHome(private val status: HttpStatusCode = HttpStatusCode.OK) {
    val requested = mutableListOf<String>()
    private val client = HttpClient(MockEngine { request ->
        requested += request.url.toString()
        if (status == HttpStatusCode.OK) {
            respond(
                File("src/test/resources/bookstoscrape/home.html").readText(),
                status,
                headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"),
            )
        } else {
            respond("", status)
        }
    })

    suspend fun check(target: CollectionTarget): String? = createBooksToScrapeTargetCheck(SITE, httpClient = client)(target)
}

private fun booksToScrape(text: String?) =
    CollectionTarget.WebScrape.SearchSession(initiatedBy = "user-1", searchQuery = text, dataSource = DataSource.BOOKS_TO_SCRAPE)

class BooksToScrapeTargetCheckTest : BehaviorSpec({

    Given("a books.toscrape.com session") {
        When("its text names a category, exactly or in part, in any letter case") {
            val home = FakeHome()
            Then("it can start") {
                home.check(booksToScrape("mystery")).shouldBeNull()
                home.check(booksToScrape("Histor")).shouldBeNull()
            }
        }

        When("its text matches no category") {
            val reason = FakeHome().check(booksToScrape("Austen"))

            Then("it is rejected, naming the text and the site's categories") {
                reason!! shouldStartWith "books.toscrape.com has no category matching 'Austen'."
                reason shouldContain "Mystery"
                reason shouldContain "Travel"
            }
        }

        When("its text is blank, which means the whole catalogue") {
            val home = FakeHome()
            Then("it can start without asking the site") {
                home.check(booksToScrape("  ")).shouldBeNull()
                home.requested.shouldBeEmpty()
            }
        }

        When("the category list cannot be read") {
            Then("it can start, and the session meets the site's real answer") {
                FakeHome(HttpStatusCode.ServiceUnavailable).check(booksToScrape("Austen")).shouldBeNull()
            }
        }
    }

    Given("a session of another source") {
        val home = FakeHome()
        val gutenberg = CollectionTarget.ApiCollection.SimpleIndexedQuery(
            initiatedBy = "user-1",
            query = "austen",
            dataSource = DataSource.GUTENBERG,
        )

        Then("it is not checked here") {
            home.check(gutenberg).shouldBeNull()
            home.requested.shouldBeEmpty()
        }
    }
})
