package org.opira.common.adapters.outbound.user

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import org.opira.common.testsupport.MockHandler
import org.opira.common.testsupport.jsonAnswer
import org.opira.common.testsupport.mockApiClient

private suspend fun mailCatcherOf(stackUrl: String = "http://stack.test:4200", handler: MockHandler): String? =
    StackSettingsRepository(mockApiClient(handler = handler), stackUrl).findMailCatcher()

class StackSettingsRepositoryTest : BehaviorSpec({

    Given("a stack that keeps its mails") {
        val settings = """{"supabaseAnonKey":"key","googleSignInEnabled":false,"mailCatcherUrl":"http://localhost:8025"}"""

        When("the app asks where they are") {
            val asked = mutableListOf<String>()
            val found = mailCatcherOf { request ->
                asked += request.url.toString()
                jsonAnswer(settings)
            }

            Then("it asks the address it signs in through, and gets the one of the mails") {
                asked shouldBe listOf("http://stack.test:4200/config.json")
                found shouldBe "http://localhost:8025"
            }
        }

        When("the address of the stack ends with a slash") {
            val asked = mutableListOf<String>()
            mailCatcherOf("http://stack.test:4200/") { request ->
                asked += request.url.toString()
                jsonAnswer(settings)
            }

            Then("the same file is read") { asked shouldBe listOf("http://stack.test:4200/config.json") }
        }
    }

    Given("a stack whose mails reach their inbox") {
        Then("there is no address to show") {
            mailCatcherOf { jsonAnswer("""{"supabaseAnonKey":"key"}""") } shouldBe null
        }
    }

    Given("no clear answer") {
        Then("a server without this file changes nothing, whatever its answer says") {
            mailCatcherOf {
                jsonAnswer("""{"mailCatcherUrl":"http://localhost:8025"}""", HttpStatusCode.NotFound)
            } shouldBe null
        }

        Then("neither does a web page in its place") {
            mailCatcherOf {
                respond("<html></html>", headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
            } shouldBe null
        }

        Then("neither does a value that is not a web address") {
            mailCatcherOf { jsonAnswer("""{"mailCatcherUrl":"javascript:alert(1)"}""") } shouldBe null
        }

        Then("neither does a failed connection") { mailCatcherOf { error("Connection refused") } shouldBe null }

        Then("neither does a server that never answers: the wait ends") { mailCatcherOf { awaitCancellation() } shouldBe null }
    }
})
