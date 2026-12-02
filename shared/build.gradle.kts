import org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
import org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED
import org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.kotest)
}

version = "1.26.0"

kotlin {
    android {
        namespace = "org.opira.book.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTestBuilder {}
    }

    iosArm64()
    iosSimulatorArm64()
    jvm()
    targets.configureEach {
        compilations.configureEach {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.add("-Xexpect-actual-classes")
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(projects.userCoreDomain)
            implementation(projects.bookCoreDomain)
            implementation(libs.ktor.client.resources)
            api(libs.supabase.auth.core)
            implementation(libs.supabase.storage.core)
            implementation(libs.koin.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.content.negotiation.client)
            implementation(libs.ktor.client.serialization)
            implementation(libs.ktor.logging.client)
            implementation(libs.ktor.client.auth)
            implementation(libs.ktor.client.websockets)
            implementation(libs.arrow.core)
            implementation(libs.arrow.fx.coroutines)
            
            // Logging
            api(libs.kermit.logger)
        }

        androidMain.dependencies {
            implementation(libs.ktor.cio.client)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.cio.client)
        }
        commonTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlin.test.core)
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotest.framework.engine)
            implementation(libs.kotest.assertions.core)
            implementation(libs.kotest.assertions.arrow)
        }
        jvmTest.dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
        }
        named("androidHostTest").dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
        }
        nativeTest.dependencies {
            implementation(libs.kotest.framework.engine)
        }
    }
}

tasks.named<Test>("jvmTest") {
    filter {
        isFailOnNoMatchingTests = false
    }
    testLogging {
        showExceptions = true
        showStandardStreams = true
        events = setOf(
            FAILED,
            PASSED
        )
        exceptionFormat = FULL
    }
}
