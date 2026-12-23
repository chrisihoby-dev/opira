package org.opira.scrapapi.scraper.adapters.outbound.google

import arrow.resilience.CircuitBreaker
import arrow.resilience.CircuitBreaker.ExecutionRejected
import arrow.resilience.Schedule
import arrow.resilience.retry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.GenericError
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.RateLimitExceeded
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.FatalError.Unauthorized
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.PageError
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult.Success

private const val GOOGLE_URL = "https://mock.googleapis.com/books/v1/volumes"
private const val PAGE_SIZE = 10

private val QUERY = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, searchLabel = "subject", searchValue = "fiction", pageIndex = 0)

private fun clientOf(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
    HttpClient(MockEngine(handler)) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

private fun fetcherOf(
    client: HttpClient,
    apiKey: String = "test-key",
    breaker: CircuitBreaker = createDefaultGoogleCircuitBreaker(),
) = ResilientGoogleApiBooksPageFetcher(
    url = GOOGLE_URL,
    apiKey = apiKey,
    httpClient = client,
    circuitBreaker = breaker,
    retrySchedule = Schedule.recurs(0),
)

private fun answering(status: HttpStatusCode, body: String, asJson: Boolean = true) = clientOf {
    if (asJson) {
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    } else {
        respond(body, status)
    }
}

class ResilientGoogleFailureHandlingTest : BehaviorSpec({

    Given("a Google Books endpoint that rejects the request") {
        When("it answers 401 with a Google error body") {
            val result = fetcherOf(answering(HttpStatusCode.Unauthorized, """{"error":{"code":401,"message":"API key not valid"}}"""))(QUERY)

            Then("the page fails fatally as unauthorized, carrying Google's message") {
                result shouldBe Unauthorized("API key not valid")
            }
        }

        When("it answers 403 with a plain text body") {
            val result = fetcherOf(answering(HttpStatusCode.Forbidden, "quota exceeded", asJson = false))(QUERY)

            Then("the page fails fatally as rate limited, with the status and raw body as message") {
                result shouldBe RateLimitExceeded("Status: 403, Raw: quota exceeded")
            }
        }

        When("it answers 429 with a Google error body") {
            val result = fetcherOf(answering(HttpStatusCode.TooManyRequests, """{"error":{"code":429,"message":"Rate limit"}}"""))(QUERY)

            Then("the page fails fatally as rate limited, carrying Google's message") {
                result shouldBe RateLimitExceeded("Rate limit")
            }
        }

        When("it answers 400 with a plain text body") {
            val result = fetcherOf(answering(HttpStatusCode.BadRequest, "bad query", asJson = false))(QUERY)

            Then("only this page is lost") {
                result shouldBe PageError("Status: 400, Raw: bad query")
            }
        }

        When("it answers 500 and no retry is left") {
            val result = fetcherOf(answering(HttpStatusCode.InternalServerError, "oops", asJson = false))(QUERY)

            Then("the session is to pause, not to go on without the page") {
                result shouldBe GenericError("Google Books kept failing (500)")
            }
        }

        When("the connection breaks before any answer") {
            val result = fetcherOf(clientOf { throw IllegalStateException("socket closed") })(QUERY)

            Then("the session is to pause, not to go on without the page") {
                result shouldBe GenericError("Google Books could not be reached (IllegalStateException)")
            }
        }

        When("it does not answer in time") {
            val slowClient = clientOf {
                delay(5_000)
                respond("{}")
            }.config { install(HttpTimeout) { requestTimeoutMillis = 50 } }
            val result = fetcherOf(slowClient, apiKey = "secret-key")(QUERY)

            Then("the session is to pause, and the message does not carry the address with the API key") {
                result shouldBe GenericError("Google Books did not answer in time")
            }
        }
    }

    Given("a Google Books circuit breaker that opens after one failure") {
        val requests = AtomicInteger(0)
        val client = clientOf {
            requests.incrementAndGet()
            respond("down", HttpStatusCode.InternalServerError)
        }
        val fetcher = fetcherOf(client, breaker = createDefaultGoogleCircuitBreaker(maxFailures = 1))

        When("failures keep coming and then another call is made") {
            fetcher(QUERY)
            fetcher(QUERY)
            val requestsBeforeRejection = requests.get()
            val rejected = fetcher(QUERY)

            Then("the call is refused as rate limited without reaching the network") {
                rejected shouldBe RateLimitExceeded("Google Books API Circuit Breaker is OPEN. Fail-fast active.")
                requests.get() shouldBe requestsBeforeRejection
            }
        }
    }

    Given("a fetcher asked for something it cannot do") {
        When("it receives a simple text query") {
            Then("it refuses the query shape") {
                shouldThrow<IllegalArgumentException> {
                    fetcherOf(answering(HttpStatusCode.OK, "{}"))(ApiFetchQuery.SimpleIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, query = "dune", pageIndex = 0))
                }
            }
        }

        When("it receives a negative page index") {
            Then("it refuses the page") {
                val failure = shouldThrow<IllegalArgumentException> {
                    fetcherOf(answering(HttpStatusCode.OK, "{}"))(QUERY.copy(pageIndex = -1))
                }
                failure.message shouldBe "pageIndex must be non-negative"
            }
        }
    }

    Given("a Google Books endpoint that answers successfully") {
        val emptyAnswer = """{"kind":"books#volumes","totalItems":0}"""

        When("page index 3 is requested with an API key") {
            var captured: Url? = null
            var sentKey: String? = null
            val fetcher = fetcherOf(clientOf { request ->
                captured = request.url
                sentKey = request.headers["X-Goog-Api-Key"]
                respond(emptyAnswer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
            })
            val result = fetcher(QUERY.copy(pageIndex = 3))

            Then("the label, value and paging are sent as parameters") {
                captured?.parameters?.get("q") shouldBe "subject:fiction"
                captured?.parameters?.get("maxResults") shouldBe PAGE_SIZE.toString()
                captured?.parameters?.get("printType") shouldBe "BOOKS"
                captured?.parameters?.get("projection") shouldBe "FULL"
                captured?.parameters?.get("startIndex") shouldBe (3 * PAGE_SIZE).toString()
                fetcher.hasApiKey.shouldBeTrue()
            }

            Then("the key is sent in a header, and the address, which is logged, does not hold it") {
                sentKey shouldBe "test-key"
                captured.toString() shouldNotContain "test-key"
            }

            Then("an answer without items is an empty successful page") {
                result.shouldBeInstanceOf<Success>().books.shouldBeEmpty()
            }
        }

        When("no API key is configured") {
            var keyWasSent = true
            val fetcher = fetcherOf(
                clientOf { request ->
                    keyWasSent = "X-Goog-Api-Key" in request.headers
                    respond(emptyAnswer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                },
                apiKey = " ",
            )
            fetcher(QUERY)

            Then("no key is sent and the fetcher reports that it has no key") {
                keyWasSent.shouldBeFalse()
                fetcher.hasApiKey.shouldBeFalse()
            }
        }
    }

    Given("the default Google resilience building blocks") {
        When("the default retry schedule is allowed two retries with a one millisecond delay") {
            val attempts = AtomicInteger(0)
            val failure = shouldThrow<IllegalStateException> {
                createDefaultGoogleRetrySchedule(maxAttempts = 2, initialDelayMs = 1).retry {
                    attempts.incrementAndGet()
                    error("still failing")
                }
            }

            Then("the first try plus two retries run before the failure is rethrown") {
                attempts.get() shouldBe 3
                failure.message shouldBe "still failing"
            }
        }

        When("the default breaker is built to open after one failure") {
            val breaker = createDefaultGoogleCircuitBreaker(maxFailures = 1)
            // Count(1) opens once the failures exceed one, so both calls still run and fail.
            repeat(2) { shouldThrow<IllegalStateException> { breaker.protectOrThrow { error("down") } } }

            Then("it rejects the next call") {
                shouldThrow<ExecutionRejected> { breaker.protectOrThrow { "never runs" } }
            }
        }
    }
})
