package org.opira.book.adapters.outbound.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeSingleton
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.opira.book.email
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.user.domain.core.AuthAccount
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess

private const val EMAIL = "reader@example.org"
private const val CREATE_ACCOUNT = "/auth/v1/admin/users"
private const val SEND_MAIL_AGAIN = "/auth/v1/resend"
private const val PAGE_SIZE = 1000

private class SentRequest(val path: String, val body: JsonObject)

/**
 * An auth server that keeps what it is asked, so the tests check the requests that really leave the book API: a real
 * [SupabaseClient], with only the network replaced.
 */
private class FakeAuthServer(
    private val createStatus: HttpStatusCode = HttpStatusCode.OK,
    private val mailStatus: HttpStatusCode = HttpStatusCode.OK,
) {
    val requests = mutableListOf<SentRequest>()

    val client: SupabaseClient = createSupabaseClient(supabaseUrl = "http://auth.test", supabaseKey = "service-role") {
        httpEngine = MockEngine { request ->
            val path = request.url.encodedPath
            requests += SentRequest(path, Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject)
            val (status, answer) = when (path) {
                CREATE_ACCOUNT if createStatus == HttpStatusCode.OK -> createStatus to """{"id":"user-123","aud":"authenticated"}"""
                CREATE_ACCOUNT if createStatus == HttpStatusCode.InternalServerError ->
                    createStatus to """{"code":500,"error_code":"unexpected_failure","msg":"Database error creating new user"}"""
                CREATE_ACCOUNT -> createStatus to """{"code":422,"error_code":"email_exists","msg":"Email already registered"}"""
                else -> mailStatus to "{}"
            }
            respond(answer, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        }
        install(Auth) {
            autoLoadFromStorage = false
            autoSaveToStorage = false
            alwaysAutoRefresh = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
        }
    }
}

/** An auth server whose list of accounts answers with [accountsOf] a page, as JSON objects, or fails when it gives `null`. */
private fun clientAnswering(accountsOf: (page: Int) -> List<String>?): SupabaseClient =
    createSupabaseClient(supabaseUrl = "http://auth.test", supabaseKey = "service-role") {
        httpEngine = MockEngine { request ->
            request.url.parameters["per_page"] shouldBe PAGE_SIZE.toString()
            val accounts = accountsOf(request.url.parameters["page"]?.toInt() ?: 1)
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            if (accounts == null) {
                respond("""{"code":500,"error_code":"unexpected_failure","msg":"Database error"}""", HttpStatusCode.InternalServerError, json)
            } else {
                respond("""{"aud":"authenticated","users":[${accounts.joinToString()}]}""", HttpStatusCode.OK, json)
            }
        }
        install(Auth) {
            autoLoadFromStorage = false
            autoSaveToStorage = false
            alwaysAutoRefresh = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
        }
    }

private fun SentRequest.confirmsTheEmail() = body.getValue("email_confirm").jsonPrimitive.boolean

private suspend fun SupabaseAuthRepository.signUpReader(): SignupBaseResponse =
    signUp(email(EMAIL), "reader", "password123", listOf("user"))

class SupabaseAuthRepositoryTest : BehaviorSpec({

    Given("an auth server that wants emails confirmed") {
        When("someone signs up") {
            val server = FakeAuthServer()
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = false).signUpReader()

            Then("the account is created unconfirmed, with its role and username") {
                val created = server.requests.first()
                created.path shouldBe CREATE_ACCOUNT
                created.confirmsTheEmail() shouldBe false
                created.body.getValue("email").jsonPrimitive.content shouldBe EMAIL
                created.body.getValue("app_metadata").jsonObject.getValue("roles").jsonArray
                    .map { it.jsonPrimitive.content } shouldContainExactly listOf("user")
                created.body.getValue("user_metadata").jsonObject.getValue("username").jsonPrimitive.content shouldBe "reader"
            }

            Then("the confirmation link is mailed, once") {
                val mail = server.requests.drop(1).shouldBeSingleton().single()
                mail.path shouldBe SEND_MAIL_AGAIN
                mail.body.getValue("type").jsonPrimitive.content shouldBe "signup"
                mail.body.getValue("email").jsonPrimitive.content shouldBe EMAIL
            }

            Then("the caller learns that the email must be confirmed") {
                result shouldBe SignupSuccess("user-123", email(EMAIL), emailConfirmationRequired = true)
            }
        }

        When("the mail cannot be sent") {
            val server = FakeAuthServer(mailStatus = HttpStatusCode.TooManyRequests)
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = false).signUpReader()

            Then("the account stands, still to be confirmed: the login page sends the mail again") {
                result shouldBe SignupSuccess("user-123", email(EMAIL), emailConfirmationRequired = true)
                server.requests.map { it.path } shouldContainExactly listOf(CREATE_ACCOUNT, SEND_MAIL_AGAIN)
            }
        }

        When("the auth server refuses the account") {
            val server = FakeAuthServer(createStatus = HttpStatusCode.UnprocessableEntity)
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = false).signUpReader()

            Then("only its reason is returned, without the address of the auth server, and no mail is asked for") {
                result.shouldBeInstanceOf<SignupError>().messageErrors shouldContainExactly listOf("Email already registered")
                server.requests.map { it.path } shouldContainExactly listOf(CREATE_ACCOUNT)
            }
        }

        When("the auth server itself fails") {
            val server = FakeAuthServer(createStatus = HttpStatusCode.InternalServerError)
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = false).signUpReader()

            Then("the answer says that no account was created, without the server's own error") {
                result shouldBe SignupError(listOf("The account could not be created. Try again later."))
            }
        }

        When("the operator creates the bootstrap admin") {
            val server = FakeAuthServer()
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = false)
                .createConfirmedAccount(email(EMAIL), "admin", "password123", listOf("admin", "user"))

            Then("the account is confirmed at once and no mail is sent") {
                server.requests.shouldBeSingleton().single().confirmsTheEmail() shouldBe true
                result shouldBe SignupSuccess("user-123", email(EMAIL))
            }
        }
    }

    Given("an auth server that confirms sign-ups at once") {
        When("someone signs up") {
            val server = FakeAuthServer()
            val result = SupabaseAuthRepository(server.client, autoConfirmEmail = true).signUpReader()

            Then("the account is confirmed and no mail is asked for") {
                server.requests.shouldBeSingleton().single().confirmsTheEmail() shouldBe true
                result shouldBe SignupSuccess("user-123", email(EMAIL))
            }
        }
    }

    Given("an auth server with more accounts than one page holds") {
        fun account(number: Int) =
            """{"id":"user-$number","aud":"authenticated","email":"reader$number@example.org","updated_at":"2026-12-31T10:00:00Z",
                "email_confirmed_at":"2026-12-31T09:00:00Z","app_metadata":{"provider":"google","providers":["google"]},
                "user_metadata":{"full_name":"Reader $number"}}"""

        When("the accounts are read, and someone signs up between two pages") {
            // The newest account comes first, so the new one moves the last account of page 1 to page 2, where it is read again.
            val pages = mapOf(1 to (1..PAGE_SIZE).map(::account), 2 to (PAGE_SIZE..PAGE_SIZE + 2).map(::account))
            val accounts = SupabaseAuthRepository(clientAnswering { page -> pages[page].orEmpty() }, autoConfirmEmail = false).fetchAccounts()

            Then("each is read once, with what a stored user is made from") {
                accounts.map { it.userId } shouldContainExactly (1..PAGE_SIZE + 2).map { "user-$it" }
                accounts.first() shouldBe AuthAccount(
                    userId = "user-1", email = email("reader1@example.org"), fromProvider = true, emailVerified = true,
                    firstName = "Reader", lastName = "1", updatedAt = Instant.parse("2026-12-31T10:00:00Z"),
                )
            }
        }

        When("the second page cannot be read") {
            val repository = SupabaseAuthRepository(
                clientAnswering { page -> if (page == 1) (1..PAGE_SIZE).map(::account) else null },
                autoConfirmEmail = false,
            )

            Then("it fails, rather than give half of the accounts") {
                shouldThrow<RestException> { repository.fetchAccounts() }
            }
        }

        When("an account has no email") {
            val client = clientAnswering { listOf("""{"id":"phone-1","aud":"authenticated","phone":"33102030405"}""", account(1)) }
            val accounts = SupabaseAuthRepository(client, autoConfirmEmail = false).fetchAccounts()

            Then("it is left out, as the webhook leaves it out") {
                accounts.map { it.userId } shouldContainExactly listOf("user-1")
            }
        }
    }
})
