package org.opira.common.ktor

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import org.opira.common.ktor.plugins.SecurityHeaders

class SecurityHeadersTest : BehaviorSpec({
    Given("a Ktor server with SecurityHeaders plugin installed") {
        When("receiving any HTTP request") {
            Then("all responses should include standard defense-in-depth security headers") {
                testApplication {
                    application {
                        install(SecurityHeaders)
                        routing {
                            get("/health") {
                                call.respondText("OK")
                            }
                        }
                    }

                    val response = client.get("/health")
                    response.status shouldBe OK
                    response.headers["X-Content-Type-Options"] shouldBe "nosniff"
                    response.headers["X-Frame-Options"] shouldBe "DENY"
                    response.headers["Strict-Transport-Security"] shouldBe "max-age=31536000; includeSubDomains"
                    response.headers["Referrer-Policy"] shouldBe "strict-origin-when-cross-origin"
                }
            }
        }
    }
})
