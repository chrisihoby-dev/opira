plugins {
    alias(libs.plugins.kotlinJvm)
}

group = "org.prj.opira"
version = "1.4.0"


dependencies {
    testImplementation(libs.konsist)
    testImplementation(libs.kotlin.test.junit5)
}

// Konsist reads the other modules' sources straight from disk, so Gradle cannot see them as inputs of this task.
// Without declaring them, `test` stays UP-TO-DATE / FROM-CACHE after a production change elsewhere
// (org.gradle.caching=true) and architecture violations go unreported. Tests are included on purpose:
// re-running for a test-only change costs seconds, while a missed input would hide a violation.
tasks.test {
    val scannedSources = rootProject.subprojects
        .filter { it.path != project.path }
        .map { module -> fileTree(module.projectDir.resolve("src")) { include("**/*.kt") } }
    inputs.files(scannedSources)
        .withPropertyName("konsistScannedSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
