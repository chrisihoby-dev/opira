package org.opira.common.infrastructure.observability


import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.uri
import io.opentelemetry.api.trace.Span
import java.util.UUID
import org.slf4j.LoggerFactory
import org.slf4j.event.Level

private val logger = LoggerFactory.getLogger("Observability")
private const val DEFAULT_OTLP_ENDPOINT = "http://127.0.0.1:4318"

fun Application.configureObservability() {
    val exporter = System.getenv("OTEL_TRACES_EXPORTER") ?: System.getProperty("otel.traces.exporter")
    val endpoint = System.getenv("OTEL_EXPORTER_OTLP_ENDPOINT")
        ?: System.getProperty("otel.exporter.otlp.endpoint")
        ?: DEFAULT_OTLP_ENDPOINT
    val isSdkDisabled = System.getenv("OTEL_SDK_DISABLED") == "true" ||
        System.getProperty("otel.sdk.disabled") == "true"

    if (isSdkDisabled || exporter == "none") {
        logger.info("OpenTelemetry telemetry exporters are DISABLED (no OTLP collector, or the SDK is disabled).")
    } else {
        logger.info("OpenTelemetry active. Telemetry streaming to the OTLP collector at: {}", endpoint)
    }

    install(CallLogging) {
        level = Level.INFO
        mdc("requestId") { call -> call.request.headers["X-Request-Id"] ?: UUID.randomUUID().toString() }
        mdc("http.response.status_code") { call -> call.response.status()?.value?.toString() }
        mdc("url.path") { call -> call.request.path() }
        mdc("url.full") { call -> call.request.uri }
    }

    intercept(ApplicationCallPipeline.Monitoring) {
        val span = Span.current()
        if (span.isRecording) {
            span.setAttribute("url.path", call.request.path())
            span.setAttribute("url.full", call.request.uri)
            span.setAttribute("http.request.method", call.request.httpMethod.value)
        }

        try {
            proceed()
        } finally {
            if (span.isRecording) {
                call.response.status()?.value?.toLong()?.let { statusCode ->
                    span.setAttribute("http.response.status_code", statusCode)
                }
            }
        }
    }
}

