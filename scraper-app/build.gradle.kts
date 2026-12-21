import java.net.InetSocketAddress
import java.net.Socket
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.kotest)
    application
}

val opentelemetryAgent = configurations.create("opentelemetryAgent")

dependencies {
    opentelemetryAgent(libs.opentelemetry.javaagent)
}

group = "org.prj.opira"

// ── Launch Guide ─────────────────────────────────────────────────────────────
// Gradle (local dev):     ./gradlew :scraper-app:run
// installDist:            ./gradlew :scraper-app:installDist
// Fat JAR:                java -javaagent:build/otel/opentelemetry-javaagent.jar -jar build/libs/scraper-app-<version>-all.jar
// ─────────────────────────────────────────────────────────────────────────────

val defaultOtlpEndpoint = "http://127.0.0.1:4318"

application {
    mainClass.set("io.ktor.server.netty.EngineMain")

    val isDevelopment: Boolean = providers.gradleProperty("development").isPresent
    applicationDefaultJvmArgs = listOf(
        "-Dio.ktor.development=$isDevelopment",
        "--enable-native-access=ALL-UNNAMED",
        "-XX:+EnableDynamicAgentLoading",
        // OTel defaults for installDist start scripts
        "-Dotel.service.name=scraper-app",
        "-Dotel.exporter.otlp.endpoint=$defaultOtlpEndpoint",
        "-Dotel.traces.exporter=otlp",
        "-Dotel.metrics.exporter=otlp",
        "-Dotel.logs.exporter=otlp",
        "-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=*",
        "-Dotel.instrumentation.logback-appender.experimental-log-attributes=true",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter=off",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter.otlp=off",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter.internal.http=off",
        "-Dotel.exporter.otlp.metrics.temporality.preference=cumulative"
    )
}

// ── OpenTelemetry Agent Distribution ──────────────────────────────────────────

val copyOtelAgent = tasks.register<Copy>("copyOtelAgent") {
    description = "Copy Otel agent"
    from(opentelemetryAgent)
    into(layout.buildDirectory.dir("otel"))
    rename { "opentelemetry-javaagent.jar" }
}

distributions {
    main {
        contents {
            from(copyOtelAgent) {
                into("agent")
            }
        }
    }
}

tasks.named<JavaExec>("run") {
    dependsOn(copyOtelAgent)
    val otelAgentFile = layout.buildDirectory.file("otel/opentelemetry-javaagent.jar")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-javaagent:${otelAgentFile.get().asFile.absolutePath}")
    })

    // Load .env file if present
    val envFile = rootProject.layout.projectDirectory.file(".env").asFile
    if (envFile.exists()) {
        envFile.readLines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isNotEmpty() && !line.startsWith("#") && line.contains("=")) {
                val idx = line.indexOf("=")
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim().removeSurrounding("\"").removeSurrounding("'")
                if (System.getenv(key) == null) {
                    environment(key, value)
                }
            }
        }
    }

    val isExplicitlyDisabled = providers.environmentVariable("OTEL_SDK_DISABLED").orNull == "true"
        || providers.systemProperty("otel.sdk.disabled").orNull == "true"

    val isOtlpReachable = if (!isExplicitlyDisabled) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", 4318), 100)
                true
            }
        }.getOrDefault(false)
    } else {
        false
    }

    val exporterMode = when {
        isExplicitlyDisabled -> "none"
        isOtlpReachable -> {
            logger.lifecycle("[Observability] OTLP collector detected at 127.0.0.1:4318. Telemetry streaming enabled.")
            "otlp"
        }
        else -> {
            logger.lifecycle("[Observability] OTLP collector (127.0.0.1:4318) is unreachable. Telemetry exporters disabled for this session.")
            "none"
        }
    }

    // Set env vars directly for gradle run (bypassing any JVM arg parsing quirks)
    environment("OTEL_SERVICE_NAME", "scraper-app")
    environment("OTEL_EXPORTER_OTLP_ENDPOINT", defaultOtlpEndpoint)
    environment("OTEL_TRACES_EXPORTER", exporterMode)
    environment("OTEL_METRICS_EXPORTER", exporterMode)
    environment("OTEL_LOGS_EXPORTER", exporterMode)
    if (exporterMode == "none") {
        environment("OTEL_SDK_DISABLED", "true")
    }
    environment("OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_MDC_ATTRIBUTES_INCLUDED", "*")
    environment("OTEL_INSTRUMENTATION_LOGBACK_APPENDER_EXPERIMENTAL_LOG_ATTRIBUTES", "true")
    environment("OTEL_EXPORTER_OTLP_METRICS_TEMPORALITY_PREFERENCE", "cumulative")
}





dependencies {
    implementation(projects.commonJvm)
    implementation(projects.shared)
    implementation(projects.bookCoreDomain)
    implementation(libs.logback)
    implementation(libs.logstash.logback.encoder)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.serialization)
    implementation(libs.ktor.content.negotiation)
    implementation(libs.ktor.server.sessions)
    implementation(libs.ktor.client.resources)
    implementation(libs.ktor.server.auth.core)
    implementation(libs.ktor.server.auth.jwt)

    implementation(libs.ktor.di)

    implementation(libs.ktor.server.resources)
    implementation(libs.ktor.server.logging)




    implementation(libs.ktor.logging.client)
    implementation(libs.ktor.content.negotiation.client)
    implementation(libs.ktor.client.auth)
    implementation(libs.ktor.cio.client)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    
    implementation(libs.opentelemetry.api)
    implementation(libs.opentelemetry.extension.kotlin)

    implementation(libs.ktor.openapi)
    implementation(libs.ktor.swagger.ui)
    implementation(libs.ktor.redoc)

    // scraping tools
    implementation(libs.ksoup.jvm)



    implementation(libs.arrow.core)
    implementation(libs.arrow.fx.coroutines)
    implementation(libs.arrow.functions)
    implementation(libs.arrow.resilience)
    // auth tools
    implementation(libs.supabase.auth.jvm)
    implementation(libs.supabase.kt.jvm)

    // database tools
    implementation(libs.postgresql)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.dao)
    implementation(libs.hikaricp)
    implementation(libs.liquibase.core)

    testImplementation(libs.ktor.server.test)
    testImplementation(testFixtures(projects.commonJvm))
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotest.framework.engine)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotest.ktor)
    testImplementation(libs.mockk)
    testImplementation(libs.test.containers.core)
    testImplementation(libs.test.containers.kotest)
    testImplementation(libs.common.compress)

}


tasks.assemble {
    dependsOn(tasks.installDist)
}
