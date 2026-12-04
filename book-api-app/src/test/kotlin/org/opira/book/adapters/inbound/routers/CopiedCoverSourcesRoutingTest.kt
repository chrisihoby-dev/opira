package org.opira.book.adapters.inbound.routers

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.headers
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.configureBookRegistrationRouting
import org.opira.common.config.apiJsonConfig
import org.opira.common.dtos.CopiedCoverSource
import org.opira.common.dtos.CopiedCoverSourcesResponse
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookRegistrationRoutes.CopiedCoverSources
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret

private data class SourcesReply(val status: HttpStatusCode, val body: String)

/** Asks which sources are copied, with [token], from a book API whose setting switches on [sources]. */
private suspend fun askCopiedSources(token: String?, sources: Set<CoverSource>): SourcesReply {
    var reply: SourcesReply? = null
    testApplication {
        environment { config = createTestConfig(serviceRole = supabaseServiceRole, signingSecret = supabaseSigningSecret) }
        application {
            dependencies.provide {
                BookCoverService(saveUploadedCover = { error("uploads are not used by this test") }, copiedSources = sources)
            }
            dependencies.provide {
                BooksRegistrationService(
                    booksValidatorSaver = { _, _, _ -> error("registration is not used by this test") },
                    bookErrorsSaver = {},
                    erroneousBookDetailsFetcher = { null },
                )
            }
            configureHTTPConf()
            configureAuth()
            configureBookRegistrationRouting()
        }
        val response = createHttpClientForTesting().get(CopiedCoverSources()) {
            headers { token?.let { append(Authorization, "Bearer $it") } }
        }
        reply = SourcesReply(response.status, response.bodyAsText())
    }
    return checkNotNull(reply)
}

private fun sources(body: String) = apiJsonConfig.decodeFromString<CopiedCoverSourcesResponse>(body)

class CopiedCoverSourcesRoutingTest : BehaviorSpec({

    val adminToken = checkNotNull(accessToken)

    Given("a stack that copies Open Library's and Gutenberg's covers") {
        val switchedOn = setOf(CoverSource.OPEN_LIBRARY, CoverSource.GUTENBERG)

        When("an admin asks which sources are copied") {
            val (status, body) = askCopiedSources(adminToken, switchedOn)

            Then("it answers 200 with both, in a fixed order, each with its host and terms") {
                status shouldBe OK
                sources(body) shouldBe CopiedCoverSourcesResponse(
                    listOf(
                        CopiedCoverSource("gutenberg", "gutenberg.org", "https://www.gutenberg.org/policy/robot_access.html"),
                        CopiedCoverSource(
                            "open-library",
                            "covers.openlibrary.org",
                            "https://openlibrary.org/dev/docs/api/covers",
                        ),
                    ),
                )
            }
        }

        When("a signed-in user without the admin role asks") {
            val (status, _) = askCopiedSources(regularUserAccessToken, switchedOn)

            Then("it answers 403") { status shouldBe Forbidden }
        }

        When("someone asks without a token") {
            val (status, _) = askCopiedSources(null, switchedOn)

            Then("it answers 401") { status shouldBe Unauthorized }
        }
    }

    Given("a stack that copies no cover, as by default") {
        When("an admin asks") {
            val (status, body) = askCopiedSources(adminToken, emptySet())

            Then("it answers 200 with no source") {
                status shouldBe OK
                sources(body) shouldBe CopiedCoverSourcesResponse(emptyList())
            }
        }
    }
})
