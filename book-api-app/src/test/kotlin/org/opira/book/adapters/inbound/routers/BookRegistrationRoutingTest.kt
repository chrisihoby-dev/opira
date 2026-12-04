package org.opira.book.adapters.inbound.routers

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.http.ContentType.Application.Json
import io.ktor.http.HttpHeaders.Authorization
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpStatusCode.Companion.Forbidden
import io.ktor.http.HttpStatusCode.Companion.OK
import io.ktor.http.HttpStatusCode.Companion.Unauthorized
import io.ktor.http.contentType
import io.ktor.server.plugins.di.dependencies
import io.ktor.server.testing.testApplication
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.bookapi.application.adapters.inbound.book.service.BookCoverService
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.configureBookRegistrationRouting
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.common.routes.BookRegistrationRoutes.Register
import org.opira.common.utils.accessToken
import org.opira.common.utils.createHttpClientForTesting
import org.opira.common.utils.createTestConfig
import org.opira.common.utils.regularUserAccessToken
import org.opira.common.utils.supabaseServiceRole
import org.opira.common.utils.supabaseSigningSecret

private val bookToRegister = BookInfosRequest(
    id = "book-1",
    title = "Domain-Driven Design",
    cover = "https://example.com/covers/ddd.jpg",
    description = "Tackling complexity in the heart of software.",
    isbn = "9780321125217",
    authors = listOf("Eric Evans"),
)

/** Posts [bookToRegister] with [token] (none when null), and says what the endpoint answered and whether it saved. */
private suspend fun postRegistration(token: String?): Pair<HttpStatusCode, Boolean> {
    var saveReached = false
    val useCase = BooksValidationStorageUseCase { _, _, _ ->
        saveReached = true
        ValidationSuccess(emptyList())
    }
    var status: HttpStatusCode? = null
    testApplication {
        environment { config = createTestConfig(serviceRole = supabaseServiceRole, signingSecret = supabaseSigningSecret) }
        application {
            dependencies.provide {
                BooksRegistrationService(
                    booksValidatorSaver = useCase,
                    bookErrorsSaver = {},
                    erroneousBookDetailsFetcher = { null },
                )
            }
            dependencies.provide { BookCoverService(saveUploadedCover = { error("covers are not used by this test") }) }
            configureHTTPConf()
            configureAuth()
            configureBookRegistrationRouting()
        }
        status = createHttpClientForTesting().post(Register()) {
            contentType(Json)
            setBody(bookToRegister)
            headers { token?.let { append(Authorization, "Bearer $it") } }
        }.status
    }
    return checkNotNull(status) to saveReached
}

class BookRegistrationRoutingTest : BehaviorSpec({

    Given("the book registration endpoint, which writes to the catalog") {
        When("an admin registers a book") {
            val (status, saveReached) = postRegistration(checkNotNull(accessToken))

            Then("it answers 200 and the book goes through validation and save") {
                status shouldBe OK
                saveReached shouldBe true
            }
        }

        When("the caller is signed in without the admin role") {
            val (status, saveReached) = postRegistration(regularUserAccessToken)

            Then("it answers 403 and nothing is saved") {
                status shouldBe Forbidden
                saveReached shouldBe false
            }
        }

        When("the caller sends no token") {
            val (status, saveReached) = postRegistration(null)

            Then("it answers 401 and nothing is saved") {
                status shouldBe Unauthorized
                saveReached shouldBe false
            }
        }

        When("the caller sends a token that does not verify") {
            val (status, saveReached) = postRegistration("not-a-real-token")

            Then("it answers 401 and nothing is saved") {
                status shouldBe Unauthorized
                saveReached shouldBe false
            }
        }
    }
})
