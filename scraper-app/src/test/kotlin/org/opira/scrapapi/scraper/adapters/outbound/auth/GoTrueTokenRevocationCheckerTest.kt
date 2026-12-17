package org.opira.scrapapi.scraper.adapters.outbound.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

private const val RAW_TOKEN = "header.payload.signature"
private const val SERVICE_KEY = "service-role-key"
private const val USER_JSON = """{"id":"00000000-0000-0000-0000-000000000001","aud":"authenticated"}"""

private fun goTrueError(code: String) = """{"code":403,"error_code":"$code","msg":"refused"}"""

/** A checker whose GoTrue is [answer]; every request it sends is kept in [sent]. */
private class FakeGoTrue(answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) {
    val sent = mutableListOf<HttpRequestData>()
    val checker = GoTrueTokenRevocationChecker(client(MockEngine { request -> sent += request; answer(request) }))
}

private fun client(engine: MockEngine): SupabaseClient =
    createSupabaseClient(supabaseUrl = "http://gotrue.test", supabaseKey = SERVICE_KEY) {
        httpEngine = engine
        install(Auth) {
            sessionManager = MemorySessionManager()
            autoLoadFromStorage = false
        }
    }

private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode) =
    respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

class GoTrueTokenRevocationCheckerTest : BehaviorSpec({

    Given("a token whose session GoTrue still holds") {
        val goTrue = FakeGoTrue { json(USER_JSON, HttpStatusCode.OK) }

        When("it is checked") {
            val revoked = goTrue.checker(RAW_TOKEN)

            Then("it is not revoked") {
                revoked shouldBe false
            }

            Then("GoTrue is asked for the token's user, with the token itself and not the service key") {
                val request = goTrue.sent.single()
                request.url.encodedPath shouldBe "/auth/v1/user"
                request.headers.getAll(HttpHeaders.Authorization) shouldBe listOf("Bearer $RAW_TOKEN")
            }
        }
    }

    Given("a token GoTrue refuses") {
        listOf("session_not_found", "user_not_found", "user_banned", "bad_jwt").forEach { code ->
            When("GoTrue answers 403 $code") {
                val revoked = FakeGoTrue { json(goTrueError(code), HttpStatusCode.Forbidden) }.checker(RAW_TOKEN)

                Then("it is revoked") {
                    revoked shouldBe true
                }
            }
        }

        When("GoTrue answers 401 without an error code") {
            val revoked = FakeGoTrue { json("""{"msg":"invalid JWT"}""", HttpStatusCode.Unauthorized) }.checker(RAW_TOKEN)

            Then("it is revoked") {
                revoked shouldBe true
            }
        }
    }

    Given("a GoTrue that cannot answer") {
        When("it fails with 500") {
            val revoked = FakeGoTrue { json("""{"msg":"database down"}""", HttpStatusCode.InternalServerError) }
                .checker(RAW_TOKEN)

            Then("the checker cannot tell") {
                revoked.shouldBeNull()
            }
        }

        When("it is too busy and answers 429") {
            val revoked = FakeGoTrue { json(goTrueError("over_request_rate_limit"), HttpStatusCode.TooManyRequests) }
                .checker(RAW_TOKEN)

            Then("the checker cannot tell") {
                revoked.shouldBeNull()
            }
        }

        When("it cannot be reached") {
            val revoked = FakeGoTrue { throw IOException("connection refused") }.checker(RAW_TOKEN)

            Then("the checker cannot tell") {
                revoked.shouldBeNull()
            }
        }
    }

    Given("a check cancelled while it waits for GoTrue") {
        val goTrue = FakeGoTrue { throw CancellationException("request stopped") }

        When("the token is checked") {
            Then("the cancellation is rethrown, not turned into an answer") {
                shouldThrow<CancellationException> { goTrue.checker(RAW_TOKEN) }
            }
        }
    }
})
