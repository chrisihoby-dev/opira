package org.opira.common

/**
 * JVM-specific implementation of [Platform].
 */
class JVMPlatform : Platform {
    override val name: String = "Java ${System.getProperty("java.version")}"
}

/**
 * Provides the current JVM [Platform] instance.
 */
actual fun getPlatform(): Platform = JVMPlatform()
