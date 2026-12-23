package org.opira.common.ktor

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.opira.common.adapters.outbound.user.dtos.ApiError

class UnhandledErrorsTest : BehaviorSpec({

    Given("routes that raise an error nobody handles") {
        When("they are called") {
            Then("a server error is answered without its message, and a client error keeps its own status and message") {
                testApplication {
                    application {
                        configureHTTPConf()
                        routing {
                            get("/database") { error("Timed out on server mongo:27017") }
                            get("/bad") { throw BadRequestException("the page must be a number") }
                            get("/unknown") { throw NotFoundException("no such book") }
                        }
                    }

                    val database = client.get("/database")
                    database.status shouldBe HttpStatusCode.InternalServerError
                    Json.decodeFromString<ApiError>(database.bodyAsText()) shouldBe
                        ApiError(500, listOf("Something went wrong on the server. Try again later."))

                    val bad = client.get("/bad")
                    bad.status shouldBe HttpStatusCode.BadRequest
                    bad.bodyAsText() shouldContain "the page must be a number"

                    val unknown = client.get("/unknown")
                    unknown.status shouldBe HttpStatusCode.NotFound
                    unknown.bodyAsText() shouldContain "no such book"
                }
            }
        }
    }
})
