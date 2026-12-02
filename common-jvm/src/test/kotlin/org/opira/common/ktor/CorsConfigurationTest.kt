package org.opira.common.ktor

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.http.HttpHeaders.AccessControlAllowOrigin
import io.ktor.http.HttpHeaders.Origin
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret

class CorsConfigurationTest : BehaviorSpec({
    Given("a Ktor application with restricted CORS origins") {
        When("an allowed origin sends a preflight OPTIONS request") {
            Then("it should include Access-Control-Allow-Origin for that origin") {
                testApplication {
                    environment {
                        config = createTestConfig(
                            serviceRole = supabaseServiceRole,
                            signingSecret = supabaseSigningSecret
                        ).apply {
                            put("cors.allowedOrigins", "http://trusted.opira.org")
                        }
                    }

                    application {
                        configureHTTPConf()
                        routing {
                            get("/data") {
                                call.respondText("DATA")
                            }
                        }
                    }

                    val response = client.options("/data") {
                        header(Origin, "http://trusted.opira.org")
                        header("Access-Control-Request-Method", "GET")
                    }
                    response.status shouldBe OK
                    response.headers[AccessControlAllowOrigin] shouldBe "http://trusted.opira.org"
                }
            }
        }

        When("an unauthorized origin sends a request") {
            Then("it should not include Access-Control-Allow-Origin for the untrusted origin") {
                testApplication {
                    environment {
                        config = createTestConfig(
                            serviceRole = supabaseServiceRole,
                            signingSecret = supabaseSigningSecret
                        ).apply {
                            put("cors.allowedOrigins", "http://trusted.opira.org")
                        }
                    }

                    application {
                        configureHTTPConf()
                        routing {
                            get("/data") {
                                call.respondText("DATA")
                            }
                        }
                    }

                    val response = client.options("/data") {
                        header(Origin, "http://evil-attacker.com")
                        header("Access-Control-Request-Method", "GET")
                    }
                    response.headers[AccessControlAllowOrigin] shouldNotBe "http://evil-attacker.com"
                }
            }
        }
    }
})
