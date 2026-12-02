import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotest)
    alias(libs.plugins.kotlinx.serialization)
}

version = "1.20.0"

kotlin {
    android {
        namespace = "org.opira.book.user_core_domain"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTestBuilder {}
    }


    iosArm64()
    iosSimulatorArm64()
    jvm()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kermit.logger)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.arrow.core)
            implementation(libs.arrow.fx.coroutines)
            implementation(libs.arrow.resilience)
            implementation(libs.arrow.functions)
            implementation(libs.kotlinx.io)
            implementation(libs.kotlinx.datetime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test.core)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotest.framework.engine)
            implementation(libs.kotest.assertions.core)
            implementation(libs.kotest.assertions.arrow)
        }
        // Add Kotest runners for JVM and Android unit tests
        jvmTest.dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
        }
        named("androidHostTest").dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
        }
    }
}
