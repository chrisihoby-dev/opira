package org.opira.common.ktor

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import org.opira.common.config.apiJsonConfig
import org.opira.common.utils.accessToken
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret

class HttpAuthTokenRestrictionTest : BehaviorSpec({
    Given("an authenticated Ktor application with configureAuth") {
        When("a client passes an access token via query parameters on a standard HTTP request") {
            Then("it should reject the request with 401 Unauthorized to prevent query string token leakage") {
                testApplication {
                    environment {
                        config = createTestConfig(
                            serviceRole = supabaseServiceRole,
                            signingSecret = supabaseSigningSecret
                        )
                    }

                    application {
                        configureHTTPConf()
                        configureAuth()
                        routing {
                            authenticate("auth-jwt") {
                                get("/protected") {
                                    call.respondText("SUCCESS")
                                }
                            }
                        }
                    }

                    val testClient = createClient {
                        install(ContentNegotiation) { json(apiJsonConfig) }
                    }

                    val response = testClient.get("/protected?token=$accessToken")
                    response.status shouldBe Unauthorized
                }
            }
        }

        When("a client passes an access token via Authorization header on a standard HTTP request") {
            Then("it should accept the request with 200 OK") {
                testApplication {
                    environment {
                        config = createTestConfig(
                            serviceRole = supabaseServiceRole,
                            signingSecret = supabaseSigningSecret
                        )
                    }

                    application {
                        configureHTTPConf()
                        configureAuth()
                        routing {
                            authenticate("auth-jwt") {
                                get("/protected") {
                                    call.respondText("SUCCESS")
                                }
                            }
                        }
                    }

                    val testClient = createClient {
                        install(ContentNegotiation) { json(apiJsonConfig) }
                    }

                    val response = testClient.get("/protected") {
                        headers { append(Authorization, "Bearer $accessToken") }
                    }
                    response.status shouldBe OK
                }
            }
        }

        When("a client passes an access token via query parameters during a WebSocket connection") {
            Then("it should allow the token and connect successfully") {
                testApplication {
                    environment {
                        config = createTestConfig(
                            serviceRole = supabaseServiceRole,
                            signingSecret = supabaseSigningSecret
                        )
                    }

                    application {
                        configureHTTPConf()
                        configureAuth()
                        routing {
                            authenticate("auth-jwt") {
                                webSocket("/ws-progress") {
                                    send(Frame.Text("WS_AUTH_OK"))
                                }
                            }
                        }
                    }

                    val wsClient = createClient {
                        install(WebSockets)
                    }

                    wsClient.webSocket("/ws-progress?token=$accessToken") {
                        val frame = incoming.receive() as Frame.Text
                        frame.readText() shouldBe "WS_AUTH_OK"
                    }
                }
            }
        }
    }
})
