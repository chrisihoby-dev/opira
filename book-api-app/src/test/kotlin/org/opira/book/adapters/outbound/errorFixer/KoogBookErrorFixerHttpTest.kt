package org.opira.book.adapters.outbound.errorFixer

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse.Failure
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse.Suggestion
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.outbound.errorFixer.AiFixerSettings
import org.opira.bookapi.application.adapters.outbound.errorFixer.buildKoogBookErrorFixer

private const val API_KEY = "test-key"
private const val CONFIGURED_MODEL = "acme/configured-model"
private const val UNAUTHORIZED = 401
private const val TOO_MANY_REQUESTS = 429
private const val INTERNAL_ERROR = 500
private const val GATEWAY_TIMEOUT = 504
private const val SLOW_RESPONSE_MS = 3_000L

private val bookMissingDescription = BookToFix(
    id = "book-1",
    title = "Original Title",
    cover = "https://example.com/original.png",
    categories = listOf("Original category"),
    description = null,
    isbn = "9780306406157",
    authors = listOf("Original Author"),
    pageCount = 320,
    language = "en",
    publishedDate = "2020-05-01",
)

/** An OpenAI-compatible chat completion whose assistant message carries [content]. */
private fun completion(content: String): String {
    val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
    return """{"id":"gen-1","object":"chat.completion","created":1,"model":"$CONFIGURED_MODEL",""" +
        """"choices":[{"index":0,"message":{"role":"assistant","content":"$escaped"},"finish_reason":"stop"}],""" +
        """"usage":{"prompt_tokens":10,"completion_tokens":10,"total_tokens":20}}"""
}

/**
 * Exercises the real Koog client against a fake OpenRouter server, so request building, JSON parsing, HTTP errors
 * and the timeout are all covered (a mocked executor would skip every one of them).
 */
class KoogBookErrorFixerHttpTest : BehaviorSpec({

    var script: suspend (ApplicationCall) -> Unit = {}
    var lastBody = ""
    var lastAuthorization: String? = null

    val server = embeddedServer(Netty, port = 0) {
        routing {
            post("/api/v1/chat/completions") {
                lastBody = call.receiveText()
                lastAuthorization = call.request.header(HttpHeaders.Authorization)
                script(call)
            }
        }
    }.start(wait = false)

    afterSpec { server.stop() }

    suspend fun serverUrl(): String = "http://localhost:${server.engine.resolvedConnectors().first().port}"

    suspend fun fix(timeout: kotlin.time.Duration = 10.seconds) = buildKoogBookErrorFixer(
        AiFixerSettings(apiKey = API_KEY, model = CONFIGURED_MODEL, timeout = timeout, baseUrl = serverUrl()),
    ).use { it(bookMissingDescription, setOf(MissingField.DESCRIPTION)) }

    Given("a model that answers with a well formed proposal") {
        script = { call ->
            call.respondText(
                completion("""{"description":"A real description.","title":"Hijacked Title","isbn":"0000000000"}"""),
                ContentType.Application.Json,
            )
        }

        When("the book is fixed") {
            val response = fix()

            Then("the model values are handed over unverified: the domain decides what is applied") {
                response.shouldBeInstanceOf<Suggestion> {
                    it.description shouldBe "A real description."
                    it.title shouldBe "Hijacked Title"
                    it.isbn shouldBe "0000000000"
                }
            }

            Then("the configured model and key are sent, and the title is fenced as untrusted data") {
                lastBody shouldContain CONFIGURED_MODEL
                lastBody shouldContain "untrusted_metadata"
                lastAuthorization shouldBe "Bearer $API_KEY"
            }
        }
    }

    Given("a provider that rejects the key") {
        script = { call ->
            call.respondText(
                """{"error":{"message":"User not found.","code":401}}""",
                ContentType.Application.Json,
                HttpStatusCode.Unauthorized,
            )
        }

        When("the book is fixed") {
            val response = fix()

            Then("the provider's code and message are reported") {
                response.shouldBeInstanceOf<Failure> {
                    it.failureCode shouldBe UNAUTHORIZED
                    it.error shouldBe "User not found."
                }
            }
        }
    }

    Given("a provider that rate limits without a JSON body") {
        script = { call -> call.respondText("slow down", ContentType.Text.Plain, HttpStatusCode.TooManyRequests) }

        When("the book is fixed") {
            val response = fix()

            Then("the rate limit status is kept") {
                response.shouldBeInstanceOf<Failure> { it.failureCode shouldBe TOO_MANY_REQUESTS }
            }
        }
    }

    Given("a provider behind OpenRouter that fails, reported as 200 with an error object in the body") {
        script = { call ->
            call.respondText(
                """{"error":{"message":"Rate limit exceeded upstream","type":"rate_limit","code":429}}""",
                ContentType.Application.Json,
            )
        }

        When("the book is fixed") {
            val response = fix()

            Then("the error's code and message are reported, so a rate limit stays a 429") {
                response.shouldBeInstanceOf<Failure> {
                    it.failureCode shouldBe TOO_MANY_REQUESTS
                    it.error shouldBe "Rate limit exceeded upstream"
                }
            }
        }
    }

    Given("a model that answers with text instead of the schema") {
        script = { call -> call.respondText(completion("Sorry, I cannot help with that."), ContentType.Application.Json) }

        When("the book is fixed") {
            val response = fix()

            Then("it becomes a failure and the stored book is untouched") {
                response.shouldBeInstanceOf<Failure> { it.failureCode shouldBe INTERNAL_ERROR }
            }
        }
    }

    Given("a provider that never answers in time") {
        script = { call ->
            delay(SLOW_RESPONSE_MS)
            call.respondText(completion("""{"description":"too late"}"""), ContentType.Application.Json)
        }

        When("the book is fixed with a short timeout") {
            val response = fix(timeout = 300.milliseconds)

            Then("the call is abandoned with a gateway timeout") {
                response.shouldBeInstanceOf<Failure> { it.failureCode shouldBe GATEWAY_TIMEOUT }
            }
        }
    }
})
