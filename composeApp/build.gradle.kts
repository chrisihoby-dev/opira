
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinx.serialization)
}

version = "1.23.0"

kotlin {
    android {
        namespace = "org.opira.book.composeapp"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTestBuilder {}

        androidResources {
            enable = true
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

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
        configureEach {
            languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
        }
        androidMain.dependencies {
            implementation(libs.cmp.ui.tooling.preview)
            implementation(libs.cmp.components.uiToolingPreview)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.ktor.cio.client)
            implementation(libs.koin.android)
        }
        commonMain.dependencies {
            implementation(libs.cmp.runtime)
            implementation(libs.cmp.foundation)
            implementation(libs.cmp.material3)
            implementation(libs.cmp.ui)
            implementation(libs.cmp.resources)
            implementation(libs.supabase.auth.core)
            implementation(libs.supabase.storage.core)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.androidx.navigation.compose)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(projects.shared)
            implementation(projects.userCoreDomain)
            implementation(projects.bookCoreDomain)
            implementation(libs.arrow.core)
            implementation(libs.material.kolor)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.coil.core)
            implementation(libs.coil.network.ktor)
            implementation(libs.composeIcons.featherIcons)
            implementation(libs.composeIcons.simpleIcons)
            implementation(libs.kermit.logger)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test.core)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotest.framework.engine)
            implementation(libs.kotest.assertions.core)
        }

        named("androidHostTest").dependencies {
            implementation(libs.kotest.runner.junit5)
            implementation(libs.kotlin.test.junit5)
            implementation(libs.mockk)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
}

// Silence cosmetic Skiko compatibility warnings for Compose targets
tasks.matching { it.name.contains("ComposeLibrariesCompatibility") }.configureEach {
    enabled = false
}


