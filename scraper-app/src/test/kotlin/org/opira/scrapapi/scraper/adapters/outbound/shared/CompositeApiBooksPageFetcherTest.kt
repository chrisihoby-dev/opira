package org.opira.scrapapi.scraper.adapters.outbound.shared

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.outbound.collection.api.ApiBooksPageFetcher
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.domain.model.book.scraped.DataSource

/** A fetcher that records which source it was asked for, under [name], and answers an empty page. */
private fun recordingFetcher(name: String, calls: MutableList<String>) = ApiBooksPageFetcher { query ->
    calls += "$name:${query.dataSource}"
    ApiFetchResult.Success(emptyList())
}

class CompositeApiBooksPageFetcherTest : BehaviorSpec({

    Given("two sources that take the same query shape, a plain search text") {
        val calls = mutableListOf<String>()
        val composite = CompositeApiBooksPageFetcher(
            fetchers = mapOf(
                DataSource.GUTENBERG to recordingFetcher("gutenberg", calls),
                DataSource.GOOGLE_BOOKS to recordingFetcher("google", calls),
            )
        )

        When("each is asked for a page") {
            composite(ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.GUTENBERG, query = "austen", pageIndex = 0))
            composite(ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, query = "austen", pageIndex = 0))

            Then("each query reaches the fetcher of the source it names, not the one its shape suggests") {
                calls shouldBe listOf("gutenberg:GUTENBERG", "google:GOOGLE_BOOKS")
            }
        }
    }

    Given("a source with no API fetcher wired") {
        val composite = CompositeApiBooksPageFetcher(fetchers = emptyMap())

        When("a page is asked from it") {
            val result = composite(
                ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.BOOKS_TO_SCRAPE, query = "poetry", pageIndex = 0)
            )

            Then("the answer is a fatal error naming the source, so the session pauses with a reason") {
                val error = result.shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
                error.message shouldBe "No API fetcher is wired for BOOKS_TO_SCRAPE"
            }
        }
    }
})
