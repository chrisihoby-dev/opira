plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.gatling)
    alias(libs.plugins.kotlinx.serialization)
}

group = "org.prj.opira"
version = "1.1.1"

dependencies {
    gatling(projects.shared)
    gatling(projects.commonJvm)
    gatling(libs.kotlinx.serialization.json)
    gatling(libs.mongodb.driver.sync)
}
