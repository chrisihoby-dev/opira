package org.opira.book.adapters.outbound.errorFixer

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.ContentType
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlin.time.Duration.Companion.seconds
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.MissingField
import org.opira.bookapi.application.adapters.outbound.errorFixer.AiFixerSettings
import org.opira.bookapi.application.adapters.outbound.errorFixer.KoogBookErrorFixer
import org.opira.bookapi.application.adapters.outbound.errorFixer.buildBookFiller

private const val CONFIGURED_MODEL = "acme/configured-model"
private const val TIMEOUT_SECONDS = 5

private val bookMissingDescription = BookToFix(
    id = "book-1",
    title = "Original Title",
    cover = "https://example.com/original.png",
    categories = listOf("Original category"),
    description = null,
    isbn = "9780306406157",
    authors = listOf("Original Author"),
    pageCount = 320,
    language = "en",
    publishedDate = "2020-05-01",
)

class BookFillerWithoutKeyTest : BehaviorSpec({

    var requests = 0
    val server = embeddedServer(Netty, port = 0) {
        routing {
            post("/api/v1/chat/completions") {
                requests++
                call.respondText("{}", ContentType.Application.Json)
            }
        }
    }.start(wait = false)

    afterSpec { server.stop() }

    suspend fun settings(apiKey: String) = AiFixerSettings(
        apiKey = apiKey,
        model = CONFIGURED_MODEL,
        timeout = TIMEOUT_SECONDS.seconds,
        baseUrl = "http://localhost:${server.engine.resolvedConnectors().first().port}",
    )

    Given("no OpenRouter key (a visitor running the stack without one)") {
        When("the fixer is asked for a missing description") {
            requests = 0
            val answer = buildBookFiller(settings(apiKey = "  "))(bookMissingDescription, setOf(MissingField.DESCRIPTION))

            Then("it proposes nothing, so catalog lookups alone decide, and no request leaves the app") {
                answer shouldBe FillerResponse.Suggestion()
                requests shouldBe 0
            }
        }
    }

    Given("an OpenRouter key") {
        Then("the language model is used") {
            val filler: MissingFieldsFiller = buildBookFiller(settings(apiKey = "test-key"))
            filler.shouldBeInstanceOf<KoogBookErrorFixer>().close()
        }
    }
})
