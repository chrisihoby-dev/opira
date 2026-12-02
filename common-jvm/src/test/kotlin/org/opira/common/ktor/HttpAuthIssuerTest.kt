package org.opira.common.ktor

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm.HMAC256
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.util.Date
import org.opira.common.utils.createTestConfig

private const val SECRET = "a-signing-secret-long-enough-for-hmac-sha256-tokens"
private const val HOSTED_DOMAIN = "abcdefgh.supabase.co"
private const val SELF_HOSTED_URL = "http://gateway:8000"
private const val TOKEN_LIFETIME_MS = 600_000L

private fun tokenIssuedBy(issuer: String): String = JWT.create()
    .withSubject("user-1")
    .withAudience("authenticated")
    .withIssuer(issuer)
    .withExpiresAt(Date(System.currentTimeMillis() + TOKEN_LIFETIME_MS))
    .sign(HMAC256(SECRET))

/** Calls a protected route of an app configured with [domain], using a token whose issuer is [issuer]. */
private suspend fun statusFor(domain: String, issuer: String): HttpStatusCode {
    var status = Unauthorized
    testApplication {
        environment {
            config = createTestConfig(serviceRole = "service-role", signingSecret = SECRET, supabaseDomain = domain)
        }
        application {
            configureHTTPConf()
            configureAuth()
            routing { authenticate("auth-jwt") { get("/protected") { call.respondText("SUCCESS") } } }
        }
        status = client.get("/protected") { bearerAuth(tokenIssuedBy(issuer)) }.status
    }
    return status
}

class HttpAuthIssuerTest : BehaviorSpec({

    Given("the issuer derived from the configured Supabase domain") {
        Then("a bare host is a hosted project, reached over HTTPS") {
            supabaseIssuer(HOSTED_DOMAIN) shouldBe "https://abcdefgh.supabase.co/auth/v1"
        }

        Then("a value with a scheme, as a self-hosted stack inside Docker uses, is kept as it is") {
            supabaseIssuer(SELF_HOSTED_URL) shouldBe "http://gateway:8000/auth/v1"
            supabaseIssuer("https://auth.example.org") shouldBe "https://auth.example.org/auth/v1"
        }

        Then("a trailing slash or surrounding spaces do not change it") {
            supabaseIssuer(" http://gateway:8000/ ") shouldBe "http://gateway:8000/auth/v1"
        }
    }

    Given("an application configured with a hosted project's domain") {
        When("a token from that project arrives") {
            Then("it is accepted") {
                statusFor(HOSTED_DOMAIN, issuer = "https://abcdefgh.supabase.co/auth/v1") shouldBe OK
            }
        }
    }

    Given("an application configured with a self-hosted URL over plain HTTP") {
        When("a token from that auth server arrives") {
            Then("it is accepted") {
                statusFor(SELF_HOSTED_URL, issuer = "http://gateway:8000/auth/v1") shouldBe OK
            }
        }

        When("a token from another issuer arrives, even a well-signed one") {
            Then("it is refused") {
                statusFor(SELF_HOSTED_URL, issuer = "https://abcdefgh.supabase.co/auth/v1") shouldBe Unauthorized
            }
        }
    }
})
