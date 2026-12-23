package org.opira.book.adapters.inbound.routers

import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.inspectors.forAll
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.maps.shouldContainKeys
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.opira.bookapi.application.adapters.inbound.configureCollectProcessApiRouting
import org.opira.bookapi.infrastructure.config.AppConfig
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.adapters.outbound.user.dtos.ApiError
import org.opira.common.adapters.outbound.user.dtos.RegistrationPayload
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ALLOWANCE = 20
private const val LIMIT_SETTING = "accounts.rateLimitPerMinute"

/** The address requests come from in a Ktor test application. */
private const val CALLER = "localhost"
private const val ANOTHER_HOST = "192.0.2.1"

private suspend fun HttpClient.checkMail(reportedAddress: String? = null): HttpResponse =
    get("/auth/mail-check/nobody@example.org") { reportedAddress?.let { header("X-Real-IP", it) } }

class AccountRequestLimitTest : BehaviorSpec({

    val mongo = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
    install(TestContainerProjectExtension(mongo))
    val mongoUrl = "mongodb://${mongo.host}:${mongo.getMappedPort(27017)}"
    val database = createMongoDatabase(mongoUrl, "books-db")

    /** The whole book API, with every allowance unused. */
    suspend fun withApi(
        trustedProxy: String? = null,
        perMinute: String? = null,
        block: suspend HttpClient.() -> Unit,
    ) = testApplication {
        environment {
            config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret).apply {
                trustedProxy?.let { put("http.trustedProxy", it) }
                perMinute?.let { put(LIMIT_SETTING, it) }
            }
        }
        application {
            dependencies.provide { database }
            configureContext()
            configureCollectProcessApiRouting()
        }
        createHttpClientForTesting().block()
    }

    Given("a caller that asks about one email after another") {
        When("it has used up its allowance") {
            Then("the checks and the sign-up are refused with an error the clients can read, and logging out is not") {
                withApi {
                    repeat(ALLOWANCE) { checkMail().status shouldBe NotFound }

                    val refused = checkMail()
                    refused.status shouldBe TooManyRequests
                    refused.body<ApiError>() shouldBe ApiError(429, listOf("Too many attempts. Wait a minute, then try again."))
                    refused.headers[HttpHeaders.RetryAfter].shouldNotBeNull()

                    get("/auth/username-check/nobody").status shouldBe TooManyRequests
                    post("/auth/signup") {
                        contentType(ContentType.Application.Json)
                        setBody(RegistrationPayload(username = "late", email = "late@example.org", password = "Reader-Passw0rd!"))
                    }.status shouldBe TooManyRequests
                    post("/auth/logout") { bearerAuth(accessToken.shouldNotBeNull()) }.status shouldNotBe TooManyRequests
                }
            }
        }

        When("it claims a new address each time, and the API has no proxy") {
            Then("it is refused all the same") {
                withApi {
                    repeat(ALLOWANCE) { checkMail(reportedAddress = "198.51.100.$it") }

                    checkMail(reportedAddress = "198.51.100.200").status shouldBe TooManyRequests
                }
            }
        }

        When("it claims a new address each time, and it is not the proxy of the API") {
            Then("it is refused all the same") {
                withApi(trustedProxy = ANOTHER_HOST) {
                    repeat(ALLOWANCE) { checkMail(reportedAddress = "198.51.100.$it") }

                    checkMail(reportedAddress = "198.51.100.200").status shouldBe TooManyRequests
                }
            }
        }

        When("the name of the proxy is unknown") {
            Then("nobody is believed, and the requests are still served") {
                withApi(trustedProxy = "no-such-host.invalid") {
                    repeat(ALLOWANCE) { checkMail(reportedAddress = "198.51.100.$it").status shouldBe NotFound }

                    checkMail(reportedAddress = "198.51.100.200").status shouldBe TooManyRequests
                }
            }
        }
    }

    Given("an operator who sets the number of requests a minute") {
        When("it is lower than usual") {
            Then("the API refuses from that number on") {
                withApi(perMinute = "3") {
                    repeat(3) { checkMail().status shouldBe NotFound }

                    checkMail().status shouldBe TooManyRequests
                }
            }
        }

        When("it is not a whole number above zero") {
            Then("the usual number applies") {
                listOf("0", "-5", "many", "").forAll { value ->
                    val config = createTestConfig(mongoUrl, supabaseServiceRole, supabaseSigningSecret)
                    config.put(LIMIT_SETTING, value)

                    AppConfig.load(config).accountRateLimitPerMinute shouldBe ALLOWANCE
                }
            }
        }
    }

    Given("a developer who reads the documentation of the API") {
        When("they look up the limited routes") {
            Then("each is there under its own path, with the refusal") {
                withApi {
                    val paths = Json.parseToJsonElement(get("/api.json").bodyAsText()).jsonObject.getValue("paths").jsonObject
                    val limited = listOf("/auth/mail-check/{email}", "/auth/username-check/{username}", "/auth/signup")

                    paths.shouldContainKeys(*limited.toTypedArray())
                    limited.forEach { path ->
                        val route = paths.getValue(path).jsonObject.values.single().jsonObject
                        route.getValue("responses").jsonObject.keys shouldContain "429"
                    }
                }
            }
        }
    }

    Given("a proxy that passes on the requests of its visitors") {
        When("one visitor has used up its allowance") {
            Then("that visitor is refused, and the next one is not") {
                withApi(trustedProxy = CALLER) {
                    repeat(ALLOWANCE) { checkMail(reportedAddress = "198.51.100.1").status shouldBe NotFound }

                    checkMail(reportedAddress = "198.51.100.1").status shouldBe TooManyRequests
                    checkMail(reportedAddress = "198.51.100.2").status shouldBe NotFound
                }
            }
        }

        When("it does not say who is asking") {
            Then("the requests are counted for the proxy itself") {
                withApi(trustedProxy = CALLER) {
                    repeat(ALLOWANCE) { checkMail() }

                    checkMail().status shouldBe TooManyRequests
                }
            }
        }
    }
})
