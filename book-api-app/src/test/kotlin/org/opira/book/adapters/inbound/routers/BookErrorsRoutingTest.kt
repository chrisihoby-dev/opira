package org.opira.book.adapters.inbound.routers

import com.auth0.jwt.JWT
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.TooManyRequests
import io.ktor.http.HttpStatusCode.Companion.UnprocessableEntity
import io.ktor.http.HttpStatusCode.Companion.InternalServerError
import io.ktor.http.HttpStatusCode.Companion.NotFound
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.inbound.errorFixer.BookErrorFixUseCase
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.QuotaLimit
import org.opira.book.domain.model.book.model.ValidationFailedItem
import org.opira.bookapi.application.adapters.inbound.configureBookErrorsHandlingRouting
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.BookErrorFixService
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NOT_FOUND_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.NO_PROPOSAL_ERROR
import org.opira.bookapi.application.adapters.inbound.errorFixer.service.QUOTA_EXCEEDED_ERROR
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.AiFixResponse
import org.opira.common.config.apiJsonConfig
import org.opira.common.dtos.BookErrorRequest
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookErrorsHandlingRoutes.AiFix
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret

private const val RETRY_AFTER_SECONDS = 30L

private val erroneousBook = ValidationFailedItem(
    id = "book-1",
    source = "API",
    title = "A Book",
    price = null,
    cover = null,
    description = null,
    isbn = null,
    authors = emptyList(),
)

/** What the endpoint answered: the status, the body and the Retry-After header. */
private data class Reply(val status: HttpStatusCode, val body: String, val retryAfter: String?)

private suspend fun postFix(
    token: String?,
    fetcher: ErroneousBookDetailsFetcher,
    useCase: BookErrorFixUseCase,
): Reply {
    var result: Reply? = null
    testApplication {
        environment { config = createTestConfig(serviceRole = supabaseServiceRole, signingSecret = supabaseSigningSecret) }
        application {
            dependencies.provide { BookErrorFixService(bookErrorFixUseCase = useCase, erroneousBookDetailsFetcher = fetcher) }
            configureHTTPConf()
            configureAuth()
            configureBookErrorsHandlingRouting()
        }
        val response = createHttpClientForTesting().post(AiFix()) {
            contentType(Json)
            setBody(BookErrorRequest(id = "book-1", errors = listOf("Description should be provided")))
            headers { token?.let { append(Authorization, "Bearer $it") } }
        }
        result = Reply(response.status, response.bodyAsText(), response.headers[HttpHeaders.RetryAfter])
    }
    return checkNotNull(result)
}

class BookErrorsRoutingTest : BehaviorSpec({

    val failingUseCase = BookErrorFixUseCase { _, _ -> error("the use case must not be reached") }
    val foundBook = ErroneousBookDetailsFetcher { erroneousBook }
    val adminToken = checkNotNull(accessToken)

    Given("the AI fix endpoint") {
        When("the erroneous book id is unknown") {
            val (status, body) = postFix(adminToken, { null }, failingUseCase)

            Then("it answers 404 with a NOT_FOUND_ERROR failure") {
                status shouldBe NotFound
                apiJsonConfig.decodeFromString<AiFixResponse.AiFixFailureResponse>(body).failureType shouldBe NOT_FOUND_ERROR
            }
        }

        When("the fix succeeds with an AI-written description and a missing cover") {
            var received: BookToFix? = null
            var receivedAdmin: String? = null
            val (status, body) = postFix(
                adminToken, foundBook,
                { adminId, stored ->
                    receivedAdmin = adminId
                    received = stored
                    BookFixResponse.Success(
                        FixProposal(
                            book = FixedBook(id = "book-1", title = "A Book", description = "Filled in."),
                            filled = mapOf(
                                MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI),
                                MissingField.ISBN to FieldProvenance(FieldOrigin.LOOKUP, "Google Books (vol1)"),
                            ),
                            stillMissing = setOf(MissingField.COVER),
                            warnings = listOf("Cover not proposed."),
                        ),
                    )
                },
            )

            Then("it answers 200 with the proposed book, where each value came from, and what is still missing") {
                status shouldBe OK
                val success = apiJsonConfig.decodeFromString<AiFixResponse.AiFixSuccessResponse>(body)
                success.fixedBook.description shouldBe "Filled in."
                success.fieldOrigins shouldBe mapOf("description" to AiFixFieldOrigin.AI, "isbn" to AiFixFieldOrigin.LOOKUP)
                success.fieldSources shouldBe mapOf("isbn" to "Google Books (vol1)")
                success.stillMissing shouldBe listOf("cover")
                success.warnings shouldBe listOf("Cover not proposed.")
            }

            Then("the use case receives the stored record, not the errors the client sent") {
                received shouldBe BookToFix(id = "book-1", title = "A Book", authors = emptyList(), detailUrl = null)
            }

            Then("the use case is told which admin asked, taken from the verified token") {
                receivedAdmin shouldBe JWT.decode(adminToken).subject
            }
        }

        When("no value could be proposed") {
            val (status, body) = postFix(
                adminToken, foundBook,
                { _, _ -> BookFixResponse.NoProposal(NoProposalReason.INSUFFICIENT_DATA, setOf(MissingField.COVER)) },
            )

            Then("it answers 422 with a NO_PROPOSAL failure explaining why") {
                status shouldBe UnprocessableEntity
                val failure = apiJsonConfig.decodeFromString<AiFixResponse.AiFixFailureResponse>(body)
                failure.failureType shouldBe NO_PROPOSAL_ERROR
                failure.error shouldContain "no title and no valid ISBN"
            }
        }

        When("the admin is over a usage limit") {
            val (status, body, retryAfter) = postFix(
                adminToken, foundBook,
                { _, _ -> BookFixResponse.QuotaExceeded(QuotaLimit.PER_ADMIN_PER_MINUTE, RETRY_AFTER_SECONDS) },
            )

            Then("it answers 429 with the wait time in the body and in Retry-After") {
                status shouldBe TooManyRequests
                retryAfter shouldBe RETRY_AFTER_SECONDS.toString()
                val failure = apiJsonConfig.decodeFromString<AiFixResponse.AiFixFailureResponse>(body)
                failure.failureType shouldBe QUOTA_EXCEEDED_ERROR
                failure.retryAfterSeconds shouldBe RETRY_AFTER_SECONDS
                failure.error shouldContain "too quickly"
            }
        }

        When("the AI provider fails") {
            val (status, _) = postFix(adminToken, foundBook, { _, _ -> BookFixResponse.ExternalFailure("401", "User not found.") })

            Then("it answers 500") {
                status shouldBe InternalServerError
            }
        }

        When("the caller is not an admin") {
            val (status, _) = postFix(regularUserAccessToken, foundBook, failingUseCase)

            Then("the request is rejected before reaching the use case") {
                status shouldBe HttpStatusCode.Forbidden
            }
        }
    }
})
