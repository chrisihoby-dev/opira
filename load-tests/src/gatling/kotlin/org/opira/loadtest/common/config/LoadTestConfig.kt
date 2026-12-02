package org.opira.loadtest.common.config

private const val DEFAULT_BASE_URL = "http://localhost:8083"
private const val DEFAULT_SMOKE_USERS = 1
private const val DEFAULT_LOAD_USERS = 50
private const val DEFAULT_STRESS_USERS = 200
private const val DEFAULT_ADMIN_LOAD_USERS = 10
private const val DEFAULT_ADMIN_STRESS_USERS = 40
private const val DEFAULT_RAMP_DURATION_SECONDS = 10L
private const val DEFAULT_LOAD_DURATION_SECONDS = 60L
private const val DEFAULT_STRESS_DURATION_SECONDS = 60L

object LoadTestConfig {
    val baseUrl: String = System.getProperty("baseUrl", DEFAULT_BASE_URL)
    val smokeUsers: Int = System.getProperty("smokeUsers")?.toIntOrNull() ?: DEFAULT_SMOKE_USERS
    val loadUsers: Int = System.getProperty("loadUsers")?.toIntOrNull() ?: DEFAULT_LOAD_USERS
    val stressUsers: Int = System.getProperty("stressUsers")?.toIntOrNull() ?: DEFAULT_STRESS_USERS
    val adminLoadUsers: Int = System.getProperty("adminLoadUsers")?.toIntOrNull() ?: DEFAULT_ADMIN_LOAD_USERS
    val adminStressUsers: Int = System.getProperty("adminStressUsers")?.toIntOrNull() ?: DEFAULT_ADMIN_STRESS_USERS
    val rampDurationSeconds: Long = System.getProperty("rampSeconds")?.toLongOrNull() ?: DEFAULT_RAMP_DURATION_SECONDS
    val loadDurationSeconds: Long = System.getProperty("durationSeconds")?.toLongOrNull() ?: DEFAULT_LOAD_DURATION_SECONDS
    val stressDurationSeconds: Long = System.getProperty("stressDurationSeconds")?.toLongOrNull() ?: DEFAULT_STRESS_DURATION_SECONDS
}
