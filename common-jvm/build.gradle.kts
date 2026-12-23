plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.kotest)
    // Test helpers shared with the services' tests and the load tests (TestUtils.kt) live in test fixtures, so they
    // and Ktor's test host stay out of the apps' runtime.
    `java-test-fixtures`
}

group = "org.prj.opira"

dependencies {
    implementation(projects.shared)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.content.negotiation)
    implementation(libs.ktor.serialization)
    implementation(libs.ktor.cors)
    implementation(libs.ktor.server.resources)
    implementation(libs.ktor.server.status.pages)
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

    // Observability dependencies for shared APM logic
    api(libs.ktor.server.logging)
    api(libs.opentelemetry.api)

    // ApplicationTestBuilder and HttpClient appear in the helpers' signatures, so their users get them too.
    testFixturesApi(libs.ktor.server.test)
    testFixturesApi(libs.ktor.client.core)
    testFixturesImplementation(projects.shared)
    testFixturesImplementation(libs.ktor.server.core)
    testFixturesImplementation(libs.ktor.server.auth.jwt)
    testFixturesImplementation(libs.ktor.content.negotiation.client)
    testFixturesImplementation(libs.ktor.client.resources)
    testFixturesImplementation(libs.ktor.serialization)

    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.framework.engine)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.ktor)
}

tasks.named<Test>("test") {
    useJUnitPlatform()
}
