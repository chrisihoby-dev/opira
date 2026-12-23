import com.google.gms.googleservices.GoogleServicesPlugin
import java.util.Properties
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

private val defaultApiHost = "10.0.2.2"
private val defaultApiPort = 8083

// The APK's version is Opira's version (gradle.properties). Android also needs an integer that grows with each release:
// major × 10000 + minor × 100 + patch, so 2.1.0 gives 20100. It only grows while minor and patch stay under 100.
private val versionCodeStep = 100

/** The Android version code of a "major.minor.patch" version. */
private fun versionCodeOf(version: String): Int {
    val parts = version.split(".").map { it.toIntOrNull() }
    require(parts.size == 3 && parts.all { it != null && it >= 0 }) { "Opira's version must be major.minor.patch, got $version" }
    val (major, minor, patch) = parts.filterNotNull()
    require(minor < versionCodeStep && patch < versionCodeStep) {
        "Minor and patch must stay under $versionCodeStep for the Android versionCode to keep growing (got $version)"
    }
    return (major * versionCodeStep + minor) * versionCodeStep + patch
}

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "org.opira.book"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "org.opira.book"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = versionCodeOf(project.version.toString())
        versionName = project.version.toString()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val localProperties = Properties()
        val localPropertiesFile = rootProject.layout.projectDirectory.file("local.properties").asFile
        if (localPropertiesFile.exists()) {
            localPropertiesFile.reader().use { reader ->
                localProperties.load(reader)
            }
        }

        val supabaseUrlValue = localProperties.getProperty("SUPABASE_URL")
            ?: providers.environmentVariable("SUPABASE_URL").orNull
            ?: ""

        val supabaseKeyValue = localProperties.getProperty("SUPABASE_KEY")
            ?: providers.environmentVariable("SUPABASE_KEY").orNull
            ?: ""

        if (supabaseUrlValue.isEmpty() || supabaseKeyValue.isEmpty()) {
            val missingKeys = "SUPABASE_URL or SUPABASE_KEY is not defined in local.properties or system environment. " +
                "Database features will be unavailable."
            // CI builds have no Supabase keys by design (CI is set on GitHub Actions), so only a local build warns.
            if (providers.environmentVariable("CI").isPresent) logger.info(missingKeys) else logger.warn("Warning: $missingKeys")
        }

        val apiHostValue = localProperties.getProperty("API_HOST")
            ?: providers.environmentVariable("API_HOST").orNull
            ?: defaultApiHost

        val apiPortValue = (localProperties.getProperty("API_PORT")
            ?: providers.environmentVariable("API_PORT").orNull
            ?: defaultApiPort.toString()).toIntOrNull() ?: defaultApiPort

        // The book API is plain HTTP on the local stack. A release build refuses plain HTTP, so it needs API_HTTPS=true.
        val apiHttpsValue = (localProperties.getProperty("API_HTTPS")
            ?: providers.environmentVariable("API_HTTPS").orNull)
            ?.trim()?.lowercase() == "true"

        // Google sign-in is offered only with GOOGLE_SIGN_IN=true, like the stack's STACK_GOOGLE_SIGNIN: the stack's auth
        // server has no Google provider until one is configured, and a button that can only fail is worse than none.
        val googleSignInValue = (localProperties.getProperty("GOOGLE_SIGN_IN")
            ?: providers.environmentVariable("GOOGLE_SIGN_IN").orNull)
            ?.trim()?.lowercase() == "true"

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrlValue\"")
        buildConfigField("String", "SUPABASE_KEY", "\"$supabaseKeyValue\"")
        buildConfigField("String", "API_HOST", "\"$apiHostValue\"")
        buildConfigField("int", "API_PORT", "$apiPortValue")
        buildConfigField("boolean", "API_HTTPS", "$apiHttpsValue")
        buildConfigField("boolean", "GOOGLE_SIGN_IN", "$googleSignInValue")
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        named("release") {
            isMinifyEnabled = false
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// google-services.json is not committed (see google-services.json.example): without it the build still runs and the
// app starts without Firebase (no push notifications, no Crashlytics).
googleServices {
    missingGoogleServicesStrategy = GoogleServicesPlugin.MissingGoogleServicesStrategy.WARN
}

// AGP 9 built-in Kotlin uses KGP 2.2.10 but KMP dependencies are compiled with 2.3.21
tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.add("-Xskip-prerelease-check")
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":shared"))
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.koin.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.cmp.runtime)
    implementation(libs.cmp.foundation)
    implementation(libs.cmp.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.cmp.ui.tooling.preview)
    
    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)
    
    // Logging
    implementation(libs.kermit.logger)
    implementation(libs.kermit.crashlytics)
    
    debugImplementation(libs.cmp.ui.tooling)
}

abstract class SetupAdbReverseTask : DefaultTask() {
    @get:Input
    abstract val ports: ListProperty<Int>

    @TaskAction
    fun execute() {
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val adbCmd = if (isWindows) "adb.exe" else "adb"
        val portList = ports.get()
        portList.forEach { port ->
            runCatching {
                ProcessBuilder(adbCmd, "reverse", "tcp:$port", "tcp:$port")
                    .redirectErrorStream(true)
                    .start()
                    .waitFor()
            }
        }
        logger.lifecycle("Configured adb reverse for ports: $portList")
    }
}

tasks.register<SetupAdbReverseTask>("setupAdbReverse") {
    description = "Automatically maps backend ports from connected Android devices/emulators to host"
    ports.set(listOf(8083, 8081))
}

tasks.matching { it.name == "installDebug" || it.name == "assembleDebug" }.configureEach {
    finalizedBy("setupAdbReverse")
}
