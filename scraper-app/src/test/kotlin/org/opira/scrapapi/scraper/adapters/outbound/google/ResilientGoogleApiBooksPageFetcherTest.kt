package org.opira.scrapapi.scraper.adapters.outbound.google

import arrow.resilience.CircuitBreaker
import arrow.resilience.CircuitBreaker.OpeningStrategy
import arrow.resilience.Schedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import org.opira.book.application.ports.outbound.collection.api.ApiFetchQuery
import org.opira.book.domain.model.book.scraped.DataSource
import org.opira.book.application.ports.outbound.collection.api.ApiFetchResult

private const val NEGATIVE_PAGE_INDEX = -1

class ResilientGoogleApiBooksPageFetcherTest : BehaviorSpec({
    Given("a configured ResilientGoogleApiBooksPageFetcher") {
        When("fetching a page with valid books from Google Books API") {
            Then("it should successfully fetch and map the books") {
                val configuredUrl = "https://mock.googleapis.com/books/v1/volumes"
                val mockEngine = MockEngine { _ ->
                    respond(
                        content = """
                            {
                                "kind": "books#volumes",
                                "totalItems": 1,
                                "items": [
                                    {
                                        "kind": "books#volume",
                                        "id": "testGoogleId",
                                        "etag": "testEtag",
                                        "selfLink": "https://example.com/books/testGoogleId",
                                        "volumeInfo": {
                                            "title": "Effective Kotlin",
                                            "authors": ["Marcin Moskala"],
                                            "publishedDate": "2020",
                                            "description": "Best practices for Kotlin",
                                            "pageCount": 350,
                                            "categories": ["Computers / Programming"],
                                            "imageLinks": {
                                                "thumbnail": "https://example.com/cover.jpg",
                                                "smallThumbnail": "https://example.com/small.jpg"
                                            }
                                        }
                                    }
                                ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }

                val httpClient = HttpClient(mockEngine) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }

                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = configuredUrl,
                    apiKey = "testKey",
                    httpClient = httpClient,
                    retrySchedule = Schedule.recurs(0)
                )

                val result = fetcher(
                    query = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                        searchLabel = "subject",
                        searchValue = "kotlin",
                        pageIndex = 0
                    )
                )

                result.shouldBeInstanceOf<ApiFetchResult.Success>()
                result.books.size shouldBe 1
                result.books[0].bookInfo.title shouldBe "Effective Kotlin"
                result.books[0].bookInfo.authors shouldBe listOf("Marcin Moskala")
                result.books[0].bookInfo.id shouldBe "testGoogleId"
            }
        }

        When("repeated API failures exceed the failure threshold") {
            Then("it should trip the Circuit Breaker to OPEN state and fail-fast without hitting network") {
                val requestCount = AtomicInteger(0)
                val mockEngine = MockEngine { _ ->
                    requestCount.incrementAndGet()
                    respond(
                        content = "Service Temporarily Unavailable",
                        status = HttpStatusCode.ServiceUnavailable
                    )
                }

                val httpClient = HttpClient(mockEngine)
                val testCircuitBreaker = CircuitBreaker(
                    openingStrategy = OpeningStrategy.Count(1),
                    resetTimeout = 10.seconds,
                    exponentialBackoffFactor = 1.0,
                    maxResetTimeout = 10.seconds
                )

                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "testKey",
                    httpClient = httpClient,
                    circuitBreaker = testCircuitBreaker,
                    retrySchedule = Schedule.recurs(0)
                )

                val query = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                    searchLabel = "subject",
                    searchValue = "kotlin",
                    pageIndex = 0
                )

                // 1st failure (Count = 1, Circuit is CLOSED)
                val res1 = fetcher(query)
                res1.shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
                requestCount.get() shouldBe 1

                // 2nd failure (Count = 2 > 1, trips Circuit to OPEN)
                val res2 = fetcher(query)
                res2.shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
                requestCount.get() shouldBe 2

                // 3rd call: Circuit Breaker is OPEN -> fails fast with RateLimitExceeded without hitting network
                val res3 = fetcher(query)
                res3.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
                res3.message shouldBe "Google Books API Circuit Breaker is OPEN. Fail-fast active."
                requestCount.get() shouldBe 2 // Network was NOT called!
            }
        }

        When("a transient 503 error is encountered") {
            Then("it should retry according to the retrySchedule and eventually succeed") {
                val requestAttempts = AtomicInteger(0)
                val mockEngine = MockEngine { _ ->
                    val count = requestAttempts.incrementAndGet()
                    if (count < 3) {
                        respond(content = "Temporary error", status = HttpStatusCode.ServiceUnavailable)
                    } else {
                        respond(
                            content = """
                                {
                                    "kind": "books#volumes",
                                    "totalItems": 1,
                                    "items": [
                                        {
                                            "kind": "books#volume",
                                            "id": "retrySuccessId",
                                            "etag": "testEtag",
                                            "selfLink": "https://example.com/books/retrySuccessId",
                                            "volumeInfo": { "title": "Recovered Book", "authors": ["Author"] }
                                        }
                                    ]
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                    }
                }

                val httpClient = HttpClient(mockEngine) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }

                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "testKey",
                    httpClient = httpClient,
                    retrySchedule = Schedule.recurs<Throwable>(3).zipLeft(Schedule.spaced(10.milliseconds))
                )

                val result = fetcher(
                    ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                        searchLabel = "subject",
                        searchValue = "kotlin",
                        pageIndex = 0
                    )
                )

                result.shouldBeInstanceOf<ApiFetchResult.Success>()
                requestAttempts.get() shouldBe 3
                result.books[0].bookInfo.title shouldBe "Recovered Book"
            }
        }

        When("Google Books API returns HTTP 429 Too Many Requests") {
            Then("it should immediately return RateLimitExceeded without retrying or tripping the Circuit Breaker") {
                val requestCount = AtomicInteger(0)
                val mockEngine = MockEngine { _ ->
                    requestCount.incrementAndGet()
                    respond(
                        content = """
                            {
                                "error": {
                                    "code": 429,
                                    "message": "Resource has been exhausted (e.g. check quota)."
                                }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }

                val httpClient = HttpClient(mockEngine) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }

                val testCircuitBreaker = CircuitBreaker(
                    openingStrategy = OpeningStrategy.Count(1),
                    resetTimeout = 10.seconds,
                    exponentialBackoffFactor = 1.0,
                    maxResetTimeout = 10.seconds
                )

                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "testKey",
                    httpClient = httpClient,
                    circuitBreaker = testCircuitBreaker,
                    retrySchedule = Schedule.recurs<Throwable>(3).zipLeft(Schedule.spaced(10.milliseconds))
                )

                val query = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                    searchLabel = "subject",
                    searchValue = "kotlin",
                    pageIndex = 0
                )

                // 1st call: Should immediately return RateLimitExceeded with exactly 1 network attempt (NO retries)
                val res1 = fetcher(query)
                res1.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
                res1.message shouldBe "Resource has been exhausted (e.g. check quota)."
                requestCount.get() shouldBe 1

                // 2nd call: Circuit Breaker must STILL be CLOSED (not tripped by 429), hitting the network again
                val res2 = fetcher(query)
                res2.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
                res2.message shouldBe "Resource has been exhausted (e.g. check quota)."
                requestCount.get() shouldBe 2

                // 3rd call: Still hits network, confirming circuit breaker remains CLOSED despite repeated 429s
                val res3 = fetcher(query)
                res3.shouldBeInstanceOf<ApiFetchResult.FatalError.RateLimitExceeded>()
                requestCount.get() shouldBe 3
            }
        }

        When("Google Books API returns 500 Internal Server Error") {
            Then("it should retry according to the retrySchedule and return a fatal error when retries are exhausted") {
                val requestCount = AtomicInteger(0)
                val mockEngine = MockEngine { _ ->
                    requestCount.incrementAndGet()
                    respond(
                        content = "Internal Server Error",
                        status = HttpStatusCode.InternalServerError
                    )
                }

                val httpClient = HttpClient(mockEngine)
                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "testKey",
                    httpClient = httpClient,
                    retrySchedule = Schedule.recurs<Throwable>(2).zipLeft(Schedule.spaced(10.milliseconds))
                )

                val query = ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                    searchLabel = "subject",
                    searchValue = "kotlin",
                    pageIndex = 0
                )

                val result = fetcher(query)
                result.shouldBeInstanceOf<ApiFetchResult.FatalError.GenericError>()
                requestCount.get() shouldBe 3 // 1 initial + 2 retries
            }
        }

        When("ResilientGoogleApiBooksPageFetcher is initialized without an API key") {
            Then("hasApiKey should be false") {
                val mockEngine = MockEngine { _ ->
                    respond(
                        content = """{"kind": "books#volumes", "totalItems": 0, "items": []}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }
                val httpClient = HttpClient(mockEngine) {
                    install(ContentNegotiation) {
                        json(Json { ignoreUnknownKeys = true })
                    }
                }
                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "",
                    httpClient = httpClient
                )
                fetcher.hasApiKey shouldBe false
            }
        }

        When("invoked with a negative pageIndex") {
            Then("it should throw IllegalArgumentException without executing network request") {
                val mockEngine = MockEngine { _ ->
                    respond(
                        content = """{"kind": "books#volumes", "totalItems": 0, "items": []}""",
                        status = HttpStatusCode.OK
                    )
                }
                val httpClient = HttpClient(mockEngine)
                val fetcher = ResilientGoogleApiBooksPageFetcher(
                    url = "https://mock.googleapis.com/books/v1/volumes",
                    apiKey = "testKey",
                    httpClient = httpClient
                )
                shouldThrow<IllegalArgumentException> {
                    fetcher(
                        ApiFetchQuery.LabelValueIndexedQuery(dataSource = DataSource.GOOGLE_BOOKS, 
                            searchLabel = "subject",
                            searchValue = "kotlin",
                            pageIndex = NEGATIVE_PAGE_INDEX
                        )
                    )
                }
            }
        }
    }
})
