package org.opira.common.services

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.deepLinkOrNull
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.createSupabaseClient
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.opira.common.testsupport.MockHandler
import org.opira.common.testsupport.jsonAnswer

private const val CODE = "one-time-code"
private const val REQUEST_TIMEOUT_MS = 10_000L
private const val SECRET_TIMEOUT_MS = 5_000L
private const val UNREACHABLE = "Cannot reach the server. Check your connection and try again."
private const val TOO_MANY = "Too many attempts. Wait a minute, then try again."
private const val NOT_FINISHED = "The sign-in with Google did not finish. Try again."

/** What the auth server answers when the code and the secret match. */
private const val SESSION =
    """{"access_token":"access","refresh_token":"refresh","expires_in":3600,"token_type":"bearer","user":null}"""

/** What it answers when they do not, and when the web container refuses one request too many. */
private const val WRONG_SECRET =
    """{"code":400,"error_code":"bad_code_verifier","msg":"code challenge does not match previously saved code verifier"}"""
private const val TOO_MANY_ATTEMPTS =
    """{"code":429,"error_code":"over_request_rate_limit","msg":"Too many attempts. Wait a minute, then try again."}"""

/** The library saves the secret in the background, so reading it here waits until it is there (or fails if it never is). */
private class AwaitedSecret : CodeVerifierCache {
    private val secret = CompletableDeferred<String>()
    override suspend fun saveCodeVerifier(codeVerifier: String) {
        secret.complete(codeVerifier)
    }
    override suspend fun loadCodeVerifier(): String = withTimeout(SECRET_TIMEOUT_MS) { secret.await() }
    override suspend fun deleteCodeVerifier() = Unit
}

/** The app's own sign-in settings on a client whose network is replaced and that keeps nothing on the machine. */
private fun appClient(secret: CodeVerifierCache, handler: MockHandler): SupabaseClient =
    createSupabaseClient(supabaseUrl = "http://auth.test", supabaseKey = "test-anon-key") {
        httpEngine = MockEngine(handler)
        install(Auth) {
            signInThroughAppLink()
            autoLoadFromStorage = false
            autoSaveToStorage = false
            alwaysAutoRefresh = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = secret
        }
    }

private suspend fun failureOf(secret: CodeVerifierCache, handler: MockHandler): Throwable =
    shouldThrowAny { appClient(secret, handler).auth.exchangeCodeForSession(CODE) }

class SignInLinkTest : BehaviorSpec({

    Given("a Google sign-in started in the app") {
        val secret = AwaitedSecret()
        var exchange = ""
        val client = appClient(secret) { request ->
            exchange = request.url.encodedPathAndQuery + " " + request.body.toByteArray().decodeToString()
            jsonAnswer(SESSION, HttpStatusCode.OK)
        }
        val opened = client.auth.getOAuthUrl(Google, redirectUrl = client.auth.config.deepLinkOrNull)
        val kept = secret.loadCodeVerifier()

        When("the browser opens") {
            val asked = Url(opened).parameters

            Then("it comes back to the app with a code: only the fingerprint of the secret is sent, never the secret") {
                asked["redirect_to"] shouldBe "opira://login-callback"
                asked["code_challenge_method"] shouldBe "s256"
                asked["code_challenge"].shouldNotBeNull()
                opened shouldNotContain kept
            }
        }

        When("the link brings the code back") {
            client.auth.exchangeCodeForSession(CODE, saveSession = false)
            val (address, body) = exchange.split(" ", limit = 2)
            val sent = Json.parseToJsonElement(body).jsonObject

            Then("the code is exchanged together with the secret") {
                address shouldBe "/auth/v1/token?grant_type=pkce"
                sent["auth_code"]?.jsonPrimitive?.content shouldBe CODE
                sent["code_verifier"]?.jsonPrimitive?.content shouldBe kept
            }
        }
    }

    Given("a link whose code cannot be exchanged") {
        listOf<Triple<String, MockHandler, String>>(
            Triple("the server cannot be reached", { error("Connection refused") }, UNREACHABLE),
            Triple("the request times out", { throw HttpRequestTimeoutException(it.url.toString(), REQUEST_TIMEOUT_MS) }, UNREACHABLE),
            Triple("there were too many attempts", { jsonAnswer(TOO_MANY_ATTEMPTS, HttpStatusCode.TooManyRequests) }, TOO_MANY),
            Triple("the auth server refuses it", { jsonAnswer(WRONG_SECRET, HttpStatusCode.BadRequest) }, NOT_FINISHED),
            Triple("the answer holds no session", { jsonAnswer("{}", HttpStatusCode.OK) }, NOT_FINISHED),
            Triple("something else answers, such as a login page", { jsonAnswer("<html>", HttpStatusCode.OK) }, NOT_FINISHED),
        ).forEach { (case, handler, message) ->
            When(case) {
                val failure = failureOf(MemoryCodeVerifierCache("secret"), handler)

                Then("the user is told") {
                    signInLinkFailureMessage(failure) shouldBe message
                }
            }
        }

        When("no sign-in was started on this phone") {
            var requests = 0
            val failure = failureOf(MemoryCodeVerifierCache()) {
                requests++
                jsonAnswer(SESSION, HttpStatusCode.OK)
            }

            Then("nothing is asked of the server and the user is not disturbed") {
                requests shouldBe 0
                signInLinkFailureMessage(failure) shouldBe null
            }
        }
    }
})
