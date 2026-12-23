package org.opira.book.domain.usecase

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.collection.scraping.ScopedUrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.scraping.UrlScraperSelector
import org.opira.book.application.ports.outbound.collection.scraping.UrlToScrapedItemConverter
import org.opira.book.application.ports.outbound.collection.storage.CollectedBookStorer
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.application.usecase.collection.getCollectedItemsFromUrls
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.RouteInfos.UrlInfosRoute

/** Two fake sites. A scraper records when its scope is opened and which addresses it read. */
private class FakeSites {
    val opened = mutableListOf<String>()
    val read = mutableListOf<String>()
    val stored = mutableListOf<CollectedBookInfos>()

    private fun scraper(site: String) = ScopedUrlToScrapedItemConverter { scrape ->
        opened += site
        scrape(
            UrlToScrapedItemConverter { route ->
                val url = (route as UrlInfosRoute).url
                read += url
                CollectedBook(ScrapedBookInfo(id = "$site:$url", detailUrl = url))
            }
        )
    }

    private val books = scraper("books")
    private val gutenberg = scraper("gutenberg")

    val selector = UrlScraperSelector { url ->
        when {
            "books.example" in url -> books
            "gutenberg.example" in url -> gutenberg
            else -> null
        }
    }

    val storer = CollectedBookStorer { books ->
        stored += books
        StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = books.size))
    }

    suspend fun run(vararg urls: String, storer: CollectedBookStorer = this.storer): List<CollectedBookInfos> =
        getCollectedItemsFromUrls(selectScraper = selector, collectedBookStorer = storer, urls = urls.toList())
}

class GetCollectedItemsFromUrlsTest : BehaviorSpec({
    Given("addresses of two sites in one batch") {
        When("they are scraped") {
            val sites = FakeSites()
            val results = sites.run(
                "https://books.example/p/1",
                "https://gutenberg.example/ebooks/2",
                "https://books.example/p/3",
            )

            Then("each one is read by the scraper of its site and the results keep the order of the addresses") {
                results.map { (it as CollectedBook).bookInfo.id } shouldContainExactly
                    listOf("books:https://books.example/p/1", "gutenberg:https://gutenberg.example/ebooks/2", "books:https://books.example/p/3")
            }

            Then("each scraper scope is opened once, and what was collected is stored") {
                sites.opened.sorted() shouldContainExactly listOf("books", "gutenberg")
                sites.stored.size shouldBe 3
            }
        }
    }

    Given("only Gutenberg addresses") {
        When("they are scraped") {
            val sites = FakeSites()
            sites.run("https://gutenberg.example/ebooks/8310")

            Then("the other site's scraper is never opened") {
                sites.opened shouldContainExactly listOf("gutenberg")
            }
        }
    }

    Given("an address no scraper reads") {
        When("it comes with an address of a known site") {
            val sites = FakeSites()
            val results = sites.run("http://169.254.169.254/latest", "https://books.example/p/1")

            Then("it is answered with an error, in its place, and never fetched") {
                results[0].shouldBeInstanceOf<BookPageError>().pageUrl shouldBe "http://169.254.169.254/latest"
                results[1].shouldBeInstanceOf<CollectedBook>()
                sites.read shouldContainExactly listOf("https://books.example/p/1")
            }

            Then("only the books are stored") {
                sites.stored.map { (it as CollectedBook).bookInfo.detailUrl } shouldContainExactly
                    listOf("https://books.example/p/1")
            }
        }

        When("it is alone") {
            val sites = FakeSites()
            val results = sites.run("https://unknown.example/x")

            Then("no scraper is opened at all") {
                results.single().shouldBeInstanceOf<BookPageError>()
                sites.opened.shouldBeEmpty()
            }
        }
    }

    Given("a store that cannot be reached") {
        When("an address is scraped") {
            val results = FakeSites().run("https://books.example/p/1", storer = { StoreOutcome.NotStored("down") })

            Then("the caller still gets the book it asked for") {
                results.single().shouldBeInstanceOf<CollectedBook>()
            }
        }
    }

    Given("the same address twice") {
        When("it is scraped") {
            val sites = FakeSites()
            val results = sites.run("https://books.example/p/1", "https://books.example/p/1")

            Then("there is one result for each") {
                results.size shouldBe 2
            }
        }
    }
})
