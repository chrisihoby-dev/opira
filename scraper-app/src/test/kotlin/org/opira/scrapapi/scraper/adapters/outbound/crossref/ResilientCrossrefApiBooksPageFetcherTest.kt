package org.opira.scrapapi.scraper.adapters.outbound.crossref

import arrow.resilience.Schedule
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.io.File
import kotlinx.serialization.json.Json
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.common.utils.scrapedBookId

private const val URL = "https://api.crossref.org/works"
private const val RETRIES = 2L
private const val FOURTH_PAGE_INDEX = 3
private const val SECOND_PAGE_INDEX = 1
private const val LAST_PAGE_BEFORE_LIMIT = 499
private const val PAGE_BEFORE_THAT = 498
private const val FIRST_PAGE_PAST_LIMIT = 500
private const val TWO_PAGES_TOTAL = 40
private const val BEYOND_LIMIT_TOTAL = 50_000
private const val SAVED_TOTAL = "\"total-results\": 3790"

/** A real answer of Crossref, saved on 2026-12-02: 20 books for "functional programming", 6 of them without authors. */
private val functionalProgrammingPage = File("src/test/resources/crossref/search-functional-programming-page-1.json").readText()

private fun pageWithTotal(total: Int) = functionalProgrammingPage.replace(SAVED_TOTAL, "\"total-results\": $total")

/** Answers every request with [status] (and [body] when it is 200), recording the requests. */
private class FakeCrossref(private val status: HttpStatusCode = HttpStatusCode.OK, private val body: String = functionalProgrammingPage) {
    val requested = mutableListOf<Url>()
    private val client = HttpClient(MockEngine { request ->
        requested += request.url
        val answer = if (status == HttpStatusCode.OK) body else """{"status":"failed","message":[]}"""
        respond(answer, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    suspend fun fetch(query: String = "functional programming", pageIndex: Int = 0): ApiFetchResult =
        ResilientCrossrefApiBooksPageFetcher(
            url = URL,
            httpClient = client,
            circuitBreaker = createDefaultCrossrefCircuitBreaker(),
            retrySchedule = Schedule.recurs<Throwable>(RETRIES),
        )(ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.CROSSREF, query, pageIndex))
}

class ResilientCrossrefApiBooksPageFetcherTest : BehaviorSpec({

    Given("a page of Crossref books") {
        When("the first page is fetched") {
            val site = FakeCrossref()
            val result = site.fetch().shouldBeInstanceOf<ApiFetchResult.Success>()
            val books = result.books.map { it.bookInfo.shouldBeInstanceOf<BookInfo.ApiBookInfo>() }

            Then("the request searches books only, with the selected fields, from offset 0") {
                val request = site.requested.single()
                request.toString().startsWith(URL) shouldBe true
                request.parameters["query.bibliographic"] shouldBe "functional programming"
                request.parameters["filter"] shouldBe "type:book"
                request.parameters["select"] shouldBe "DOI,title,author,ISBN,published,subject"
                request.parameters["rows"] shouldBe "20"
                request.parameters["offset"] shouldBe "0"
            }

            Then("every work becomes an API book") {
                books.size shouldBe CROSSREF_ROWS
            }

            Then("a book carries its DOI link, the id made from it, its ISBN-13, author and year, and no description") {
                val book = books.first { it.title == "Beginning Functional JavaScript" }
                book.detailUrl shouldBe "https://doi.org/10.1007/978-1-4842-2656-8"
                book.id shouldBe scrapedBookId("https://doi.org/10.1007/978-1-4842-2656-8")
                book.isbn shouldBe "9781484226551"
                book.authors shouldBe listOf("Anto Aravinth")
                book.publishedDate shouldBe "2017"
                book.description shouldBe null
                book.cover shouldBe null
            }

            Then("a work Crossref lists without authors has none, rather than an empty list") {
                books.first { it.detailUrl == "https://doi.org/10.1007/978-1-4471-3215-8" }.authors shouldBe null
            }

            Then("it is not the last page: 3,790 results remain") {
                result.isLastPage shouldBe false
            }
        }

        When("a later page is fetched") {
            val site = FakeCrossref()
            site.fetch(pageIndex = FOURTH_PAGE_INDEX)

            Then("the offset is the page index times 20") {
                site.requested.single().parameters["offset"] shouldBe "60"
            }
        }
    }

    Given("Crossref's totals and its offset limit") {
        When("a page reaches the total") {
            val result = FakeCrossref(body = pageWithTotal(TWO_PAGES_TOTAL)).fetch(pageIndex = SECOND_PAGE_INDEX)

            Then("it is the last page") {
                result.shouldBeInstanceOf<ApiFetchResult.Success>().isLastPage shouldBe true
            }
        }

        When("a search has more than 10,000 results") {
            val big = pageWithTotal(BEYOND_LIMIT_TOTAL)

            Then("the page ending at offset 10,000 is the last one, and the page before it is not") {
                FakeCrossref(body = big).fetch(pageIndex = LAST_PAGE_BEFORE_LIMIT)
                    .shouldBeInstanceOf<ApiFetchResult.Success>().isLastPage shouldBe true
                FakeCrossref(body = big).fetch(pageIndex = PAGE_BEFORE_THAT)
                    .shouldBeInstanceOf<ApiFetchResult.Success>().isLastPage shouldBe false
            }
        }

        When("a page past the limit is asked for") {
            val site = FakeCrossref()
            val result = site.fetch(pageIndex = FIRST_PAGE_PAST_LIMIT).shouldBeInstanceOf<ApiFetchResult.Success>()

            Then("Crossref is not called, and the empty page ends the collection") {
                site.requested.shouldBeEmpty()
                result.books.shouldBeEmpty()
                result.isLastPage shouldBe true
            }
        }

        When("Crossref answers 404") {
            Then("the page is empty and the last one") {
                val result = FakeCrossref(HttpStatusCode.NotFound).fetch().shouldBeInstanceOf<ApiFetchResult.Success>()
                result.books.shouldBeEmpty()
                result.isLastPage shouldBe true
            }
        }
    }

    Given("a Crossref that refuses or fails") {
        When("it keeps answering 429") {
            val site = FakeCrossref(HttpStatusCode.TooManyRequests)
            val result = site.fetch()

            Then("the request is retried, then the session is paused as rate limited") {
                site.requested.size shouldBe (RETRIES + 1).toInt()
                result.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
            }
        }

        When("it keeps answering 503") {
            Then("the failure is fatal, so the session pauses for a resume") {
                FakeCrossref(HttpStatusCode.ServiceUnavailable).fetch()
                    .shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
            }
        }

        When("it answers 403") {
            Then("the session pauses: Crossref may have blocked the client") {
                FakeCrossref(HttpStatusCode.Forbidden).fetch()
                    .shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
            }
        }

        When("it answers 400") {
            val site = FakeCrossref(HttpStatusCode.BadRequest)
            val result = site.fetch()

            Then("only that page fails, without a retry") {
                site.requested.size shouldBe 1
                result.shouldBeInstanceOf<ApiFetchResult.PageError>()
            }
        }
    }

    Given("Crossref's dates and names") {
        When("a date has a year, a month and a day") {
            Then("it is written as an ISO date") {
                isoDate(CrossrefDate(listOf(listOf(2017, 5, 3)))) shouldBe "2017-05-03"
            }
        }

        When("a date has missing parts") {
            Then("it stops at the first missing one, and a date without a year is none") {
                isoDate(CrossrefDate(listOf(listOf(2017, null, 3)))) shouldBe "2017"
                isoDate(CrossrefDate(listOf(listOf(null)))) shouldBe null
                isoDate(CrossrefDate()) shouldBe null
            }
        }

        When("a contributor is a person, an organisation, or neither") {
            Then("the person is 'given family', the organisation its name, and neither is no author") {
                displayName(CrossrefContributor(given = "Anto", family = "Aravinth")) shouldBe "Anto Aravinth"
                displayName(CrossrefContributor(family = "Aravinth")) shouldBe "Aravinth"
                displayName(CrossrefContributor(name = "The Kotlin Team")) shouldBe "The Kotlin Team"
                displayName(CrossrefContributor()) shouldBe null
            }
        }
    }
})
