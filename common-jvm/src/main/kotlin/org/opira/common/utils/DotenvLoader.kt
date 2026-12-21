package org.opira.common.utils

import arrow.core.raise.catch
import java.io.File

private const val OTLP_PORT = 4318
private const val OTLP_HOST = "127.0.0.1"
private const val OTLP_PROBE_TIMEOUT_MS = 100

/**
 * Searches for a local .env file in standard working directory locations
 * (e.g. project root or parent directory) and sets any missing system properties.
 *
 * This ensures that direct IDE execution and debugging (such as right-clicking
 * `fun main()`) automatically loads local environment variables without requiring
 * external IDE plugins like EnvFile.
 */
fun loadDotEnvIfPresent() {
    val candidateLocations = listOf(
        File(".env"),
        File("../.env"),
        File("../../.env")
    )
    val envFile = candidateLocations.firstOrNull { it.exists() && it.isFile } ?: return
    envFile.readLines().forEach { parseAndSetEnvLine(it.trim()) }

    // Auto-detect if a local OTLP collector is reachable
    autoDetectOtlpCollector()
}

private fun parseAndSetEnvLine(line: String) {
    if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) return

    val delimiterIndex = line.indexOf("=")
    val key = line.substring(0, delimiterIndex).trim()
    val value = line.substring(delimiterIndex + 1).trim()
        .removeSurrounding("\"")
        .removeSurrounding("'")

    if (key.isNotEmpty() && System.getenv(key) == null && System.getProperty(key) == null) {
        System.setProperty(key, value)
    }
}

private fun autoDetectOtlpCollector() {
    val isExplicitlyDisabled = System.getenv("OTEL_SDK_DISABLED") == "true" ||
        System.getProperty("otel.sdk.disabled") == "true"

    if (isExplicitlyDisabled) return

    val isCollectorReachable = catch({
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(OTLP_HOST, OTLP_PORT), OTLP_PROBE_TIMEOUT_MS)
            true
        }
    }) { false }

    if (!isCollectorReachable) {
        if (System.getProperty("otel.traces.exporter") == null && System.getenv("OTEL_TRACES_EXPORTER") == null) {
            System.setProperty("otel.traces.exporter", "none")
            System.setProperty("otel.metrics.exporter", "none")
            System.setProperty("otel.logs.exporter", "none")
            System.setProperty("otel.sdk.disabled", "true")
        }
    }
}
