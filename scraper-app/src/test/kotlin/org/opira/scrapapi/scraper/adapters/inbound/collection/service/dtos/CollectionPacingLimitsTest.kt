package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.collection.CollectionTarget

// The limits as the owner chose them (session log 2026-12-03, decision DB2), written out so a change to the
// production constants has to change this test too.
private const val FEWEST_REQUESTS_AT_ONCE = 1
private const val BOOKS_TO_SCRAPE_MOST_REQUESTS_AT_ONCE = 10
private const val GUTENBERG_MOST_REQUESTS_AT_ONCE = 3
private const val DEFAULT_REQUESTS_AT_ONCE = 3
private const val SHORTEST_DELAY_MS = 0L

private const val TOO_MANY = 50
private const val NEGATIVE_CONCURRENCY = -5
private const val NEGATIVE_DELAY_MS = -500L
private const val CHOSEN_CONCURRENCY = 2
private const val CHOSEN_DELAY_MS = 1_500L

private fun booksToScrape(concurrency: Int? = null, delayMs: Long? = null) =
    BooksCollectionRequest(
        type = CollectionTypeDto.SCRAPE,
        dataSource = DataSourceDto.BOOKS_TO_SCRAPE,
        searchText = "Mystery",
        concurrency = concurrency,
        delayMs = delayMs,
    ).toTarget("admin").shouldBeInstanceOf<CollectionTarget.WebScrape.SearchSession>()

private fun gutenberg(concurrency: Int? = null, delayMs: Long? = null) =
    BooksCollectionRequest(
        type = CollectionTypeDto.API,
        dataSource = DataSourceDto.GUTENBERG,
        query = "Austen",
        concurrency = concurrency,
        delayMs = delayMs,
    ).toTarget("admin").shouldBeInstanceOf<CollectionTarget.ApiCollection.SimpleIndexedQuery>()

class CollectionPacingLimitsTest : BehaviorSpec({

    Given("a request to collect from Books to Scrape, a site built for scraping practice") {
        When("it asks for more requests at once than the form offers") {
            Then("the session runs at most 10 at once") {
                booksToScrape(concurrency = TOO_MANY).concurrency shouldBe BOOKS_TO_SCRAPE_MOST_REQUESTS_AT_ONCE
            }
        }

        When("it asks for none, or a negative number") {
            Then("the session still runs one at a time, instead of pausing on its first batch") {
                booksToScrape(concurrency = 0).concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
                booksToScrape(concurrency = NEGATIVE_CONCURRENCY).concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
            }
        }

        When("it asks for a negative delay") {
            Then("the delay becomes zero") {
                booksToScrape(delayMs = NEGATIVE_DELAY_MS).delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it names no pace") {
            Then("the defaults are kept") {
                val target = booksToScrape()
                target.concurrency shouldBe DEFAULT_REQUESTS_AT_ONCE
                target.delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it names a pace within the limits") {
            Then("that pace is kept") {
                val target = booksToScrape(concurrency = CHOSEN_CONCURRENCY, delayMs = CHOSEN_DELAY_MS)
                target.concurrency shouldBe CHOSEN_CONCURRENCY
                target.delayMs shouldBe CHOSEN_DELAY_MS
            }
        }
    }

    Given("a request to collect from Gutenberg, through Gutendex, a free service run by volunteers") {
        When("it asks for more requests at once than Gutendex should get") {
            Then("the session asks for at most 3 pages at once") {
                gutenberg(concurrency = TOO_MANY).concurrency shouldBe GUTENBERG_MOST_REQUESTS_AT_ONCE
            }
        }

        When("it asks for none, or a negative number") {
            Then("the session asks for one page at a time") {
                gutenberg(concurrency = 0).concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
                gutenberg(concurrency = NEGATIVE_CONCURRENCY).concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
            }
        }

        When("it asks for a negative delay") {
            Then("the delay becomes zero") {
                gutenberg(delayMs = NEGATIVE_DELAY_MS).delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it names no pace") {
            Then("the defaults are kept") {
                val target = gutenberg()
                target.concurrency shouldBe DEFAULT_REQUESTS_AT_ONCE
                target.delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it names a pace within the limits") {
            Then("that pace is kept") {
                val target = gutenberg(concurrency = CHOSEN_CONCURRENCY, delayMs = CHOSEN_DELAY_MS)
                target.concurrency shouldBe CHOSEN_CONCURRENCY
                target.delayMs shouldBe CHOSEN_DELAY_MS
            }
        }
    }

    Given("a request to resume a Books to Scrape session") {
        When("it asks for too many requests at once and a negative delay") {
            val sanitized = ResumeSessionRequest(concurrency = TOO_MANY, delayMs = NEGATIVE_DELAY_MS).forBooksToScrape()

            Then("it is brought back within the limits") {
                sanitized.concurrency shouldBe BOOKS_TO_SCRAPE_MOST_REQUESTS_AT_ONCE
                sanitized.delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it asks for none") {
            Then("the session runs one at a time") {
                ResumeSessionRequest(concurrency = 0).forBooksToScrape().concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
            }
        }

        When("it names no pace") {
            val sanitized = ResumeSessionRequest().forBooksToScrape()

            Then("nothing is overridden, so the session keeps its stored pace") {
                sanitized.concurrency shouldBe null
                sanitized.delayMs shouldBe null
            }
        }
    }

    Given("a request to resume a Gutenberg session") {
        When("it asks for too many requests at once and a negative delay") {
            val sanitized = ResumeSessionRequest(concurrency = TOO_MANY, delayMs = NEGATIVE_DELAY_MS).forGutenberg()

            Then("it is brought back within the limits") {
                sanitized.concurrency shouldBe GUTENBERG_MOST_REQUESTS_AT_ONCE
                sanitized.delayMs shouldBe SHORTEST_DELAY_MS
            }
        }

        When("it asks for none") {
            Then("the session asks for one page at a time") {
                ResumeSessionRequest(concurrency = 0).forGutenberg().concurrency shouldBe FEWEST_REQUESTS_AT_ONCE
            }
        }

        When("it names no pace") {
            val sanitized = ResumeSessionRequest().forGutenberg()

            Then("nothing is overridden, so the session keeps its stored pace") {
                sanitized.concurrency shouldBe null
                sanitized.delayMs shouldBe null
            }
        }
    }
})
