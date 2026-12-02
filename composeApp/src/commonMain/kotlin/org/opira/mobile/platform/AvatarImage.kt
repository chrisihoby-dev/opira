package org.opira.mobile.platform

/**
 * Downscales and JPEG-compresses raw image bytes intended for use as a user avatar.
 * Returns the input unchanged on platforms without an implementation yet (e.g., iOS).
 */
expect fun compressForAvatar(bytes: ByteArray): ByteArray
