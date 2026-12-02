package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.domain.model.book.scraped.DataSource

private const val ASKED_CONCURRENCY = 5
private const val SHORT_DELAY_MS = 200L
private const val LONG_DELAY_MS = 3_000L

private fun crossrefRequest(query: String? = "functional programming", concurrency: Int? = null, delayMs: Long? = null) =
    BooksCollectionRequest(
        type = CollectionTypeDto.API,
        dataSource = DataSourceDto.CROSSREF,
        query = query,
        concurrency = concurrency,
        delayMs = delayMs,
    )

class CrossrefCollectionRequestTest : BehaviorSpec({

    Given("a request to collect from Crossref") {
        When("it carries a search text") {
            val target = crossrefRequest(query = "  functional programming ").toTarget("admin")

            Then("it becomes a plain-text API session for Crossref, with the text trimmed") {
                val query = target.shouldBeInstanceOf<CollectionTarget.ApiCollection.SimpleIndexedQuery>()
                query.dataSource shouldBe DataSource.CROSSREF
                query.query shouldBe "functional programming"
                query.initiatedBy shouldBe "admin"
            }
        }

        When("it asks for more requests at once, or a shorter delay, than Crossref's public pool allows") {
            val target = crossrefRequest(concurrency = ASKED_CONCURRENCY, delayMs = SHORT_DELAY_MS).toTarget("admin")

            Then("the session runs one request at a time, at least 1.2 s apart") {
                val query = target.shouldBeInstanceOf<CollectionTarget.ApiCollection.SimpleIndexedQuery>()
                query.concurrency shouldBe CROSSREF_CONCURRENCY
                query.delayMs shouldBe CROSSREF_MIN_DELAY_MS
            }
        }

        When("it asks for a longer delay") {
            val target = crossrefRequest(delayMs = LONG_DELAY_MS).toTarget("admin")

            Then("the longer delay is kept") {
                target.shouldBeInstanceOf<CollectionTarget.ApiCollection.SimpleIndexedQuery>().delayMs shouldBe LONG_DELAY_MS
            }
        }

        When("its search text is blank or missing") {
            Then("it is refused, so a session never walks the whole of Crossref") {
                crossrefRequest(query = " ").validate() shouldContainExactly listOf("Crossref query cannot be blank")
                crossrefRequest(query = null).validate() shouldContainExactly listOf("Crossref query cannot be blank")
            }
        }

        When("its search text is there") {
            Then("it is valid") {
                crossrefRequest().validate().shouldBeEmpty()
            }
        }
    }

    Given("a request to resume a Crossref session") {
        When("it asks for more requests at once and a shorter delay") {
            val sanitized = ResumeSessionRequest(concurrency = ASKED_CONCURRENCY, delayMs = SHORT_DELAY_MS).forCrossref()

            Then("it is brought back to Crossref's pace") {
                sanitized.concurrency shouldBe CROSSREF_CONCURRENCY
                sanitized.delayMs shouldBe CROSSREF_MIN_DELAY_MS
            }
        }

        When("it names no delay") {
            val sanitized = ResumeSessionRequest(concurrency = ASKED_CONCURRENCY).forCrossref()

            Then("the session keeps its stored delay, and still runs one request at a time") {
                sanitized.delayMs shouldBe null
                sanitized.concurrency shouldBe CROSSREF_CONCURRENCY
            }
        }
    }
})
