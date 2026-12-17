plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.kotest)
}

group = "org.prj.opira"

dependencies {
    implementation(projects.shared)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.content.negotiation)
    implementation(libs.ktor.serialization)
    implementation(libs.ktor.cors)
    implementation(libs.ktor.server.resources)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.auth.core)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.client.resources)

    implementation(libs.ktor.cio.client)
    implementation(libs.ktor.content.negotiation.client)
    implementation(libs.ktor.logging.client)

    implementation(libs.kotlinx.serialization.json)
    // Arrow's `catch`: Opira catches failures with it, never with `runCatching` (Detekt ForbiddenMethodCall).
    implementation(libs.arrow.core)
    implementation(libs.ktor.server.test)

    // Observability dependencies for shared APM logic
    api(libs.ktor.server.logging)
    api(libs.opentelemetry.api)

    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.framework.engine)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.ktor)
}

tasks.named<Test>("test") {
    useJUnitPlatform()
}
