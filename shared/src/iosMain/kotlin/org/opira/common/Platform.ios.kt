package org.opira.common

import platform.UIKit.UIDevice

/**
 * iOS-specific implementation of [Platform].
 */
class IOSPlatform : Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
    override val isIos: Boolean = true
}

/**
 * Provides the current iOS [Platform] instance.
 */
actual fun getPlatform(): Platform = IOSPlatform()
