package org.opira.scrapapi.scraper.infrastructure.config

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.request.get
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.log
import io.ktor.server.testing.testApplication
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.Span
import io.opentelemetry.context.Context
import io.opentelemetry.extension.kotlin.asContextElement
import kotlinx.coroutines.withContext
import org.opira.common.infrastructure.observability.configureObservability

private const val PROGRESS_PATH = "/collection/session/session-1/progress"

/** A span that is being recorded and keeps what is written on it. */
private class RecordingSpan(val attributes: MutableMap<String, Any?> = mutableMapOf()) : Span by Span.getInvalid() {
    override fun isRecording() = true
    override fun <T : Any> setAttribute(key: AttributeKey<T>, value: T?): Span = apply { attributes[key.key] = value }
}

/** What one request leaves in the log (the fields of its line in the JSON file) and in the trace. */
private data class Recorded(val logFields: Map<String, String>, val spanAttributes: Map<String, Any?>)

private suspend fun recordingOf(address: String): Recorded {
    val span = RecordingSpan()
    val lines = ListAppender<ILoggingEvent>().apply { start() }
    testApplication {
        application {
            // As the OpenTelemetry agent does: a current span, with the whole query already on it.
            intercept(ApplicationCallPipeline.Setup) {
                span.setAttribute("url.query", address.substringAfter('?', ""))
                withContext(Context.current().with(span).asContextElement()) { proceed() }
            }
            configureObservability()
            (log as Logger).addAppender(lines)
        }
        client.get(address)
    }
    val requestLine = lines.list.firstOrNull { "url.path" in it.mdcPropertyMap }.shouldNotBeNull()
    return Recorded(requestLine.mdcPropertyMap, span.attributes)
}

class RequestLoggingTest : BehaviorSpec({

    Given("a progress address that carries the session token") {
        When("the token is the only parameter") {
            (val logFields, val spanAttributes) = recordingOf("$PROGRESS_PATH?token=SECRET")

            Then("the log line keeps the path alone") {
                logFields["url.full"] shouldBe PROGRESS_PATH
            }

            Then("the trace keeps the path alone, and the query recorded by the agent is replaced") {
                spanAttributes["url.full"] shouldBe PROGRESS_PATH
                spanAttributes["url.query"] shouldBe ""
            }
        }

        When("it stands among other parameters, in capitals") {
            (val logFields, val spanAttributes) = recordingOf("$PROGRESS_PATH?page=2&TOKEN=SECRET&size=10")

            Then("only the token is left out") {
                logFields["url.full"] shouldBe "$PROGRESS_PATH?page=2&size=10"
                spanAttributes["url.full"] shouldBe "$PROGRESS_PATH?page=2&size=10"
                spanAttributes["url.query"] shouldBe "page=2&size=10"
            }
        }
    }

    Given("an address without a token") {
        When("it has parameters") {
            (val logFields, val spanAttributes) = recordingOf("/collection/sessions?page=0&search=a%20b")

            Then("it is recorded as it was asked") {
                logFields["url.full"] shouldBe "/collection/sessions?page=0&search=a%20b"
                spanAttributes["url.query"] shouldBe "page=0&search=a%20b"
            }
        }

        When("it has none") {
            (val logFields, val spanAttributes) = recordingOf("/collection/sessions")

            Then("nothing is added to it") {
                logFields["url.full"] shouldBe "/collection/sessions"
                spanAttributes["url.full"] shouldBe "/collection/sessions"
            }
        }
    }
})
