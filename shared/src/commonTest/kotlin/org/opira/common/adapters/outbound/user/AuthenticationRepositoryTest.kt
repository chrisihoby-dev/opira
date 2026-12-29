package org.opira.common.adapters.outbound.user

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpStatusCode
import org.opira.common.testsupport.MockHandler
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.types.MailCatcherFinder
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginErrorSource

private const val INVALID_CREDENTIALS_MESSAGE =
    "Login credentials are invalid. Check that your mail and password are correct"
private const val UNREACHABLE_MESSAGE = "Cannot reach the server. Check your connection and try again."
private const val REQUEST_TIMEOUT_MS = 10_000L

/** What a self-hosted GoTrue answers for a wrong email or password (the same for both, by design). */
private const val GOTRUE_INVALID_CREDENTIALS =
    """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""

/** What it answers to the right password of an account whose email is not confirmed. */
private const val GOTRUE_EMAIL_NOT_CONFIRMED =
    """{"code":400,"error_code":"email_not_confirmed","msg":"Email not confirmed"}"""

/** What the web container answers, in the auth server's own format, to an address that sent too many requests. */
private const val TOO_MANY_ATTEMPTS =
    """{"code":429,"error_code":"over_request_rate_limit","msg":"Too many attempts. Wait a minute, then try again.","errorMessages":["Too many attempts. Wait a minute, then try again."]}"""

/**
 * A real [SupabaseClient] whose HTTP engine is a [MockEngine]: the adapter goes through Supabase's own request and error
 * handling, and only the network is replaced. Sessions stay in memory, so no test touches the machine's settings.
 */
private fun supabaseAnswering(handler: MockHandler): SupabaseClient =
    createSupabaseClient(supabaseUrl = "http://auth.test", supabaseKey = "test-anon-key") {
        httpEngine = MockEngine(handler)
        install(Auth) {
            autoLoadFromStorage = false
            autoSaveToStorage = false
            alwaysAutoRefresh = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
        }
    }

private suspend fun loginAgainst(mailCatcher: MailCatcherFinder = MailCatcherFinder { null }, handler: MockHandler): LoginError {
    val response = AuthenticationRepository(supabaseAnswering(handler), mailCatcher).login("reader@example.org", "secret")
    return response.shouldBeInstanceOf<LoginError>()
}

class AuthenticationRepositoryTest : BehaviorSpec({

    Given("an auth server that cannot be reached") {
        When("the connection fails") {
            val error = loginAgainst { error("Connection refused") }

            Then("the user is told the server is unreachable, and no field is blamed") {
                error.messageErrors shouldBe listOf(UNREACHABLE_MESSAGE)
                error.source shouldBe LoginErrorSource.NETWORK_ERROR
            }
        }

        When("the request times out") {
            val error = loginAgainst { request ->
                throw HttpRequestTimeoutException(request.url.toString(), REQUEST_TIMEOUT_MS)
            }

            Then("it is reported as a network failure too") {
                error.messageErrors shouldBe listOf(UNREACHABLE_MESSAGE)
                error.source shouldBe LoginErrorSource.NETWORK_ERROR
            }
        }
    }

    Given("an auth server that answers") {
        When("it refuses the email and password") {
            val error = loginAgainst { jsonAnswer(GOTRUE_INVALID_CREDENTIALS, HttpStatusCode.BadRequest) }

            Then("the message stays generic and both fields are blamed, so it never reveals whether the account exists") {
                error.messageErrors shouldBe listOf(INVALID_CREDENTIALS_MESSAGE)
                error.source shouldBe LoginErrorSource.BOTH
            }
        }

        When("it says that the email is not confirmed yet, which it does only after the right password") {
            val error = loginAgainst { jsonAnswer(GOTRUE_EMAIL_NOT_CONFIRMED, HttpStatusCode.BadRequest) }

            Then("the user is told what to do, and no field is blamed") {
                error.messageErrors shouldBe listOf("Your email is not confirmed yet. Open the link we sent you, then log in.")
                error.source shouldBe LoginErrorSource.GENERIC
            }
        }

        When("too many attempts came from this address") {
            val error = loginAgainst { jsonAnswer(TOO_MANY_ATTEMPTS, HttpStatusCode.TooManyRequests) }

            Then("the user is told to wait, and the email and password are not blamed") {
                error.messageErrors shouldBe listOf("Too many attempts. Wait a minute, then try again.")
                error.source shouldBe LoginErrorSource.GENERIC
            }
        }

        When("it fails in a way that is neither a refusal nor a network failure") {
            val error = loginAgainst { jsonAnswer("not json", HttpStatusCode.OK) }

            Then("the generic message is kept, with no field blamed") {
                error.messageErrors shouldBe listOf(INVALID_CREDENTIALS_MESSAGE)
                error.source shouldBe LoginErrorSource.GENERIC
            }
        }
    }

    Given("a stack that keeps its mails instead of sending them") {
        var lookups = 0
        val mailCatcher = MailCatcherFinder {
            lookups++
            "http://localhost:8025"
        }

        When("the auth server says that the email is not confirmed yet") {
            val error = loginAgainst(mailCatcher) { jsonAnswer(GOTRUE_EMAIL_NOT_CONFIRMED, HttpStatusCode.BadRequest) }

            Then("the user is told where the link is, not to look in an inbox it never reached") {
                error.messageErrors shouldBe listOf(
                    "Your email is not confirmed yet. This is a local demo: on the computer that runs it, open " +
                        "http://localhost:8025 to find the link, then log in."
                )
                error.source shouldBe LoginErrorSource.GENERIC
            }
        }

        When("it refuses the email and password") {
            lookups = 0
            val error = loginAgainst(mailCatcher) { jsonAnswer(GOTRUE_INVALID_CREDENTIALS, HttpStatusCode.BadRequest) }

            Then("the message stays generic, and nobody asks where the mails are") {
                error.messageErrors shouldBe listOf(INVALID_CREDENTIALS_MESSAGE)
                lookups shouldBe 0
            }
        }
    }

    Given("an email that is not an email") {
        When("the user tries to log in") {
            var requests = 0
            val response = AuthenticationRepository(supabaseAnswering { requests++; error("unexpected request") }) { null }
                .login("not-an-email", "secret")

            Then("the email field is blamed and no request is sent") {
                val error = response.shouldBeInstanceOf<LoginError>()
                error.source shouldBe LoginErrorSource.EMAIL
                requests shouldBe 0
            }
        }
    }
})
