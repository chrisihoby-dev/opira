
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotest)
}

version = "1.24.0"

kotlin {
    android {
        namespace = "org.opira.book.book_core_domain"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTestBuilder {}
    }


    iosArm64()
    iosSimulatorArm64()
    jvm()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlin.test.core)
            implementation(libs.kotlinx.coroutines.test)

            implementation(libs.kermit.logger)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.arrow.core)
            implementation(libs.arrow.fx.coroutines)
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
            implementation(libs.arrow.core)
        }
        // Add Kotest runners for JVM and Android unit tests
        jvmTest.dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
            implementation(libs.arrow.core)
        }
        named("androidHostTest").dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
        }
    }
}

