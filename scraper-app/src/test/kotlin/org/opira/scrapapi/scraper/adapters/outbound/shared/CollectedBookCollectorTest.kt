package org.opira.scrapapi.scraper.adapters.outbound.shared

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.resources.Resources
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.collection.storage.StoreOutcome
import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.common.config.apiJsonConfig
import org.opira.common.dtos.CollectedBookDto
import org.opira.common.dtos.CollectedBookDto.ApiBook
import org.opira.common.dtos.CollectedBookDto.Error
import org.opira.common.dtos.CollectedBookDto.ScrapedBook
import org.opira.common.dtos.IntegrationProcessReport

private fun idleHttpClient() = HttpClient(MockEngine { respondOk() })

private val JSON_ANSWER = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

/** A client set up like the scraper's own (JSON, typed routes, a bearer token it can renew) in front of a fake book API. */
private fun bookApiClient(answer: MockRequestHandler) = HttpClient(MockEngine(answer)) {
    install(ContentNegotiation) { json(apiJsonConfig) }
    install(Resources)
    install(Auth) {
        bearer {
            loadTokens { BearerTokens("expired", null) }
            refreshTokens { BearerTokens("renewed", null) }
        }
    }
}

class CollectedBookCollectorTest : BehaviorSpec({

    Given("a successfully scraped book") {
        val scraped = ScrapedBookInfo(
            id = "9780755649242",
            collectedBy = "gutenberg",
            title = "Tremont",
            price = "12.50",
            cover = "https://img.example/cover.jpg",
            category = "Fiction",
            detailUrl = "https://books.example/book/9780755649242",
            description = "A description",
            isbn = "9780755649242",
            authors = listOf("Arnold"),
            publishedDate = "2020-01-01",
            pageCount = 320,
            language = "en",
            downloadLinks = mapOf("epub" to "https://dl.example/b.epub"),
        )

        When("it is converted to a transport DTO") {
            val dto = convertToCollectedBookDto(CollectedBook(scraped))

            Then("every scraped field is carried over to a ScrapedBook") {
                dto shouldBe ScrapedBook(
                    id = "9780755649242",
                    collectedBy = "gutenberg",
                    title = "Tremont",
                    price = "12.50",
                    cover = "https://img.example/cover.jpg",
                    category = "Fiction",
                    detailUrl = "https://books.example/book/9780755649242",
                    description = "A description",
                    isbn = "9780755649242",
                    authors = listOf("Arnold"),
                    publishedDate = "2020-01-01",
                    pageCount = 320,
                    language = "en",
                    downloadLinks = mapOf("epub" to "https://dl.example/b.epub"),
                )
            }
        }
    }

    Given("a book collected from a catalog API") {
        val api = ApiBookInfo(
            id = "OL1W",
            collectedBy = "openlibrary",
            title = "Kotlin in Action",
            price = null,
            cover = "https://covers.example/1.jpg",
            category = "Programming",
            detailUrl = "https://openlibrary.org/works/OL1W",
            description = "Guide",
            isbn = "9781617293290",
            authors = listOf("Dmitry Jemerov"),
            publishedDate = "2017",
            pageCount = 360,
            language = "en",
            previewLink = "https://preview.example/ol1w",
        )

        When("it is converted to a transport DTO") {
            val dto = convertToCollectedBookDto(CollectedBook(api))

            Then("every API field, including the preview link, is carried over to an ApiBook") {
                dto shouldBe ApiBook(
                    id = "OL1W",
                    collectedBy = "openlibrary",
                    title = "Kotlin in Action",
                    price = null,
                    cover = "https://covers.example/1.jpg",
                    category = "Programming",
                    detailUrl = "https://openlibrary.org/works/OL1W",
                    description = "Guide",
                    isbn = "9781617293290",
                    authors = listOf("Dmitry Jemerov"),
                    publishedDate = "2017",
                    pageCount = 360,
                    language = "en",
                    previewLink = "https://preview.example/ol1w",
                )
            }
        }
    }

    Given("collection failures of every kind") {
        When("an access refusal carries the refused page URL") {
            val dto = convertToCollectedBookDto(AccessRefusedError("HTTP 403", "https://shop.example/p/1"))

            Then("the error DTO is keyed by that URL and prefixed as an access refusal") {
                dto shouldBe Error(
                    id = "https://shop.example/p/1",
                    detailUrl = "https://shop.example/p/1",
                    errorMessage = "Access refused: HTTP 403",
                )
            }
        }

        When("an access refusal has no page URL") {
            val dto = convertToCollectedBookDto(AccessRefusedError("circuit open"))

            Then("the error DTO falls back to the UNKNOWN_URL id and has no detail URL") {
                dto shouldBe Error(
                    id = "UNKNOWN_URL",
                    detailUrl = null,
                    errorMessage = "Access refused: circuit open",
                )
            }
        }

        When("a book page fails to parse") {
            val dto = convertToCollectedBookDto(BookPageError("empty details", "https://shop.example/p/2"))

            Then("the error DTO is keyed by the page URL and prefixed as a page error") {
                dto shouldBe Error(
                    id = "https://shop.example/p/2",
                    detailUrl = "https://shop.example/p/2",
                    errorMessage = "Page error: empty details",
                )
            }
        }

        When("the whole collection process fails") {
            val dto = convertToCollectedBookDto(CollectionProcessError("boom"))

            Then("the error DTO uses the PROCESS_ERROR id and has no detail URL") {
                dto shouldBe Error(
                    id = "PROCESS_ERROR",
                    errorMessage = "Process error: boom",
                )
            }
        }
    }

    Given("a collector whose integration endpoint answers with a report") {
        val received = mutableListOf<List<CollectedBookDto>>()
        val collector = CollectedBookCollector(idleHttpClient()) { dtos ->
            received += dtos
            IntegrationProcessReport(
                bookProcessedCount = 3,
                bookProcessSuccessCount = 2,
                bookProcessFailureCount = 1,
                externalErrorsCount = 4,
            )
        }

        When("a mixed batch is stored") {
            val report = collector(
                listOf(
                    CollectedBook(ScrapedBookInfo(id = "a")),
                    BookPageError("bad", "https://shop.example/p/3"),
                    CollectionProcessError("oops"),
                )
            )

            Then("the converted DTOs are posted once, in order") {
                received.size shouldBe 1
                received.single().map { it.id } shouldContainExactly listOf("a", "https://shop.example/p/3", "PROCESS_ERROR")
            }

            Then("the integration report is mapped field by field to the domain report") {
                report shouldBe StoreOutcome.Stored(
                    ProcessReportModel(
                        bookProcessedCount = 3,
                        bookProcessSuccessCount = 2,
                        bookProcessFailureCount = 1,
                        externalErrorsCount = 4,
                    )
                )
            }
        }
    }

    Given("a collector whose integration endpoint is unreachable") {
        val collector = CollectedBookCollector(idleHttpClient()) { error("connection refused") }
        val batch = listOf(
            CollectedBook(ScrapedBookInfo(id = "a")),
            CollectedBook(ScrapedBookInfo(id = "b")),
        )

        When("a batch is stored") {
            val outcome = collector(batch)

            Then("no exception escapes and the batch is reported as not stored, without the error's own text") {
                outcome shouldBe StoreOutcome.NotStored("the call to the book service failed (IllegalStateException)")
            }
        }
    }

    Given("the real call to the book API") {
        val batch = listOf(CollectedBook(ScrapedBookInfo(id = "a")))
        suspend fun store(answer: MockRequestHandler) = CollectedBookCollector(bookApiClient(answer), integrationPost("SCRAP"))(batch)

        When("the book API stores the batch") {
            val outcome = store { respond("""{"bookProcessedCount":1,"bookProcessSuccessCount":1}""", HttpStatusCode.OK, JSON_ANSWER) }

            Then("its report is returned") {
                outcome shouldBe StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = 1, bookProcessSuccessCount = 1))
            }
        }

        When("the book API refuses the token with a JSON body") {
            val outcome = store {
                respond("""{"code":401,"errorMessages":["Token is not valid or has expired"]}""", HttpStatusCode.Unauthorized, JSON_ANSWER)
            }

            Then("the refusal is not read as a report without errors") {
                outcome shouldBe StoreOutcome.NotStored("the book service refused them (HTTP 401)")
            }
        }

        When("the token has expired and the renewed one is accepted") {
            val outcome = store { request ->
                if (request.headers[HttpHeaders.Authorization] == "Bearer renewed") {
                    respond("""{"bookProcessedCount":1}""", HttpStatusCode.OK, JSON_ANSWER)
                } else {
                    respond("{}", HttpStatusCode.Unauthorized, JSON_ANSWER)
                }
            }

            Then("the batch is stored") {
                outcome shouldBe StoreOutcome.Stored(ProcessReportModel(bookProcessedCount = 1))
            }
        }

        When("the book API fails") {
            val outcome = store { respond("", HttpStatusCode.InternalServerError) }

            Then("the batch is reported as not stored") {
                outcome shouldBe StoreOutcome.NotStored("the book service refused them (HTTP 500)")
            }
        }
    }

    Given("a collector whose coroutine is cancelled while the batch is being posted") {
        val collector = CollectedBookCollector(idleHttpClient()) { throw CancellationException("scraping stopped") }

        When("a batch is stored") {
            Then("the cancellation is rethrown, not turned into a fallback report") {
                shouldThrow<CancellationException> { collector(listOf(CollectedBook(ScrapedBookInfo(id = "a")))) }
            }
        }
    }
})
