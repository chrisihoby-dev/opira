package org.opira.common

/**
 * Minimal abstraction describing the running platform in a KMP project.
 * Actual implementations live in platform-specific source sets.
 */
interface Platform {
    val name: String
    val isAndroid: Boolean get() = false
    val isIos: Boolean get() = false
}

/**
 * Provides the current [Platform] implementation for the active target.
 */
expect fun getPlatform(): Platform
