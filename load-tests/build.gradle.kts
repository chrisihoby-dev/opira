plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.gatling)
    alias(libs.plugins.kotlinx.serialization)
}

group = "org.prj.opira"

dependencies {
    gatling(projects.shared)
    gatling(projects.commonJvm)
    // Fallback tokens for the scenarios (accessToken, expiredAccessToken).
    gatling(testFixtures(projects.commonJvm))
    gatling(libs.kotlinx.serialization.json)
    gatling(libs.mongodb.driver.sync)
}
