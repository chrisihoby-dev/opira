package org.opira.common

import android.os.Build

/**
 * Android-specific implementation of [Platform].
 */
class AndroidPlatform : Platform {
    override val name: String = "Android ${Build.VERSION.SDK_INT}"
    override val isAndroid: Boolean = true
}

/**
 * Provides the current Android [Platform] instance.
 */
actual fun getPlatform(): Platform = AndroidPlatform()
