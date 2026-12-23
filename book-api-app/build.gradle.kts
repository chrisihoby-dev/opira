import java.net.InetSocketAddress
import java.net.Socket
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlinx.serialization)
    kotlin("kapt")
    application
}

val opentelemetryAgent = configurations.create("opentelemetryAgent")

dependencies {
    opentelemetryAgent(libs.opentelemetry.javaagent)
}

group = "org.prj.opira"

// ── Launch Guide ─────────────────────────────────────────────────────────────
// Gradle (local dev):     ./gradlew :book-api-app:run
// installDist:            ./gradlew :book-api-app:installDist
// Fat JAR:                java -javaagent:build/otel/opentelemetry-javaagent.jar -jar build/libs/book-api-app-<version>-all.jar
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
        "-Dotel.service.name=book-api-app",
        "-Dotel.exporter.otlp.endpoint=$defaultOtlpEndpoint",
        "-Dotel.traces.exporter=otlp",
        "-Dotel.metrics.exporter=otlp",
        "-Dotel.logs.exporter=otlp",
        "-Dotel.instrumentation.logback-appender.experimental.mdc-attributes.included=*",
        "-Dotel.instrumentation.logback-appender.experimental-log-attributes=true",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter=off",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter.otlp=off",
        "-Dio.opentelemetry.javaagent.slf4j.simpleLogger.log.io.opentelemetry.exporter.internal.http=off",
        "-Dotel.exporter.otlp.metrics.temporality.preference=cumulative",
        "-Djava.net.preferIPv4Stack=true"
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
    environment("OTEL_SERVICE_NAME", "book-api-app")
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
    systemProperty("java.net.preferIPv4Stack", "true")
}





dependencies {
    implementation(projects.commonJvm)
    implementation(projects.shared)
    implementation(projects.bookCoreDomain)
    implementation(projects.userCoreDomain)
    implementation(libs.logback)
    implementation(libs.logstash.logback.encoder)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)

    // Firebase Admin for pushing notifications
    implementation(libs.firebase.admin)
    implementation(libs.ktor.config.yaml)
    implementation(libs.ktor.server.auth.core)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.sessions)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.content.negotiation)

    implementation(libs.ktor.client.resources)
    implementation(libs.ktor.cors)
    implementation(libs.ktor.di)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.server.resources)
    implementation(libs.ktor.server.logging)

    implementation(libs.ktor.cio.client)
    implementation(libs.mongodb.driver.kotlin.coroutine)
    implementation(libs.mongodb.driver.sync)
    implementation(libs.flamingock.core)
    implementation(libs.flamingock.community)
    implementation(libs.flamingock.mongodb.sync.targetsystem)
    implementation(libs.flamingock.mongodb.sync.auditstore)
    kapt(libs.flamingock.processor)
    implementation(libs.ktor.logging.client)
    implementation(libs.ktor.content.negotiation.client)
    implementation(libs.kotlinx.serialization.json)
    // Declared, not left to Supabase, which brings an older version: the code must compile against the one it runs with.
    implementation(libs.kotlinx.datetime)

    implementation(libs.opentelemetry.api)

    implementation(libs.arrow.core)
    implementation(libs.arrow.fx.coroutines)
    implementation(libs.arrow.functions)


    implementation(libs.ktor.openapi)
    implementation(libs.ktor.swagger.ui)
    implementation(libs.ktor.redoc)


    implementation(libs.supabase.storage.jvm)
    implementation(libs.supabase.auth.jvm)
    implementation(libs.supabase.kt.jvm)

    // Koog, stable artifacts only: the OpenRouter client, the executor with structured output, and @LLMDescription.
    // The clients find their HTTP client at run time (ServiceLoader), so the Ktor one is needed on the runtime path.
    implementation(libs.koog.prompt.executor.openrouter.client)
    implementation(libs.koog.prompt.executor.model)
    implementation(libs.koog.agents.tools)
    runtimeOnly(libs.koog.http.client.ktor)



    testImplementation(libs.ktor.server.test)
    testImplementation(testFixtures(projects.commonJvm))
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotest.framework.engine)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.ktor)
    testImplementation(libs.mockk)
    testImplementation(libs.test.containers.core)
    testImplementation(libs.test.containers.kotest)
    testImplementation(libs.common.compress)
}


tasks.named<Zip>("shadowJar") {
    isZip64 = true
}

tasks.assemble {
    dependsOn(tasks.installDist)
}

// Manual evaluation of the book fixer against the golden set (spends API quota and money, so it is not part of `check`):
//   ./gradlew :book-api-app:evaluateBookFixer -Pmodels=deepseek/deepseek-chat-v3-0324,openai/gpt-4o-mini [-Plimit=10] [-Pout=build/evaluation]
tasks.register<JavaExec>("evaluateBookFixer") {
    group = "verification"
    description = "Runs the book fixer over the golden set for each model and reports accuracy, failures, latency and cost."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.opira.book.evaluation.FixEvaluationKt")
    args(listOf("models", "limit", "out").mapNotNull { name -> providers.gradleProperty(name).orNull?.let { "--$name=$it" } })
}

// Cleans the collected-books data stored before the collected-books lifecycle (dry run by default: it only reports).
//   ./gradlew :book-api-app:cleanCollectedBooks                      report only
//   ./gradlew :book-api-app:cleanCollectedBooks -Papply              changes the data (back up the three collections first)
//   ./gradlew :book-api-app:cleanCollectedBooks -Pdatabase=books-db  another database (default books-db)
// MONGO_ENDPOINT is read from the environment, else from .env.
tasks.register<JavaExec>("cleanCollectedBooks") {
    group = "application"
    description = "Merges duplicate scraped records and removes the ones already resolved in books (dry run unless -Papply)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.opira.bookapi.maintenance.CleanCollectedBooksKt")

    val envFile = rootProject.layout.projectDirectory.file(".env").asFile
    if (System.getenv("MONGO_ENDPOINT") == null && envFile.exists()) {
        envFile.readLines().map(String::trim).firstOrNull { it.startsWith("MONGO_ENDPOINT=") }?.let { line ->
            environment("MONGO_ENDPOINT", line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'"))
        }
    }
    args(
        buildList {
            if (providers.gradleProperty("apply").isPresent) add("--apply")
            providers.gradleProperty("database").orNull?.let { add("--database=$it") }
        }
    )
}

// Copy of valid books' covers into the stack's storage, one source at a time (see CopyBookCovers.kt):
//   ./gradlew :book-api-app:copyBookCovers -Psource=gutenberg -Plimit=50        dry run: counts only, nothing downloaded
//   ./gradlew :book-api-app:copyBookCovers -Psource=gutenberg -Plimit=50 -Papply changes data (the source must be in COVER_COPY_SOURCES)
//   ./gradlew :book-api-app:copyBookCovers -Presume=RUN_ID -Papply              continues a stopped run
//   ./gradlew :book-api-app:copyBookCovers -Pundo=RUN_ID                        puts a run's covers back
tasks.register<JavaExec>("copyBookCovers") {
    // Reads the book API's settings, taken from .env when the shell does not set them (never printed).
    group = "application"
    description = "Copies the covers of valid books from one source into the stack's storage (dry run unless -Papply)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.opira.bookapi.maintenance.covers.CopyBookCoversKt")

    val envFile = rootProject.layout.projectDirectory.file(".env").asFile
    val envFileLines = if (envFile.exists()) envFile.readLines().map(String::trim) else emptyList()
    listOf(
        "MONGO_ENDPOINT", "SUPABASE_DOMAIN", "SUPABASE_SERVICE_ROLE",
        "COVER_COPY_SOURCES", "COVER_COPY_CONTACT", "COVER_COPY_TIMEOUT_SECONDS",
    ).forEach { name ->
        if (System.getenv(name) == null) {
            envFileLines.firstOrNull { it.startsWith("$name=") }?.let { line ->
                environment(name, line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'"))
            }
        }
    }
    val options = listOf("source", "limit", "resume", "undo", "database")
    args(
        buildList {
            if (providers.gradleProperty("apply").isPresent) add("--apply")
            options.forEach { name -> providers.gradleProperty(name).orNull?.let { add("--$name=$it") } }
        }
    )
}

// Bulk enrichment of erroneous books from catalogs:
//   ./gradlew :book-api-app:enrichBooks -Pmissing=description -Ppresent=isbn -Plimit=200   dry run and a review file
//   ./gradlew :book-api-app:enrichBooks ... -Papply                                         changes the data (back up first)
//   ./gradlew :book-api-app:enrichBooks -Presume=RUN_ID -Papply                             continues a stopped run
//   ./gradlew :book-api-app:enrichBooks -Pundo=RUN_ID                                       puts a run's records back
// Other options: -Pstage=catalog|ai -Psource=api|scrap|all -Psources=catalog,openlibrary -Pevery=K (one record in K) -Pbudget=N -Psample=N -Psampledir=PATH -Pdatabase=NAME
tasks.register<JavaExec>("enrichBooks") {
    // The AI stage reads OPENROUTER_API_KEY / OPENROUTER_MODEL: taken from .env when the shell does not set them (never printed).
    group = "application"
    description = "Fills missing fields of erroneous books from catalogs (dry run unless -Papply)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.opira.bookapi.maintenance.enrichment.EnrichBooksKt")

    val envFile = rootProject.layout.projectDirectory.file(".env").asFile
    if (System.getenv("MONGO_ENDPOINT") == null && envFile.exists()) {
        envFile.readLines().map(String::trim).firstOrNull { it.startsWith("MONGO_ENDPOINT=") }?.let { line ->
            environment("MONGO_ENDPOINT", line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'"))
        }
    }
    val envFileLines = if (envFile.exists()) envFile.readLines().map(String::trim) else emptyList()
    listOf("OPENROUTER_API_KEY", "OPENROUTER_MODEL").forEach { name ->
        if (System.getenv(name) == null) {
            envFileLines.firstOrNull { it.startsWith("$name=") }?.let { line ->
                environment(name, line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'"))
            }
        }
    }
    val options = mapOf(
        "stage" to "stage", "missing" to "missing", "present" to "present", "source" to "source", "sources" to "sources", "every" to "every",
        "limit" to "limit", "budget" to "daily-budget", "resume" to "resume", "undo" to "undo",
        "sample" to "sample-size", "sampledir" to "sample-dir", "database" to "database",
    )
    args(
        buildList {
            if (providers.gradleProperty("apply").isPresent) add("--apply")
            options.forEach { (property, flag) -> providers.gradleProperty(property).orNull?.let { add("--$flag=$it") } }
        }
    )
}
