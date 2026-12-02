package org.opira.mobile.platform

import androidx.compose.runtime.Composable

/**
 * Lightweight, platform-agnostic image picker for use from Compose screens.
 * Android exposes camera and gallery; iOS is a stub for now.
 */
expect class ImagePicker {
    fun pickFromGallery()
    fun takePhoto()
}

@Composable
expect fun rememberImagePicker(onResult: (ByteArray?) -> Unit): ImagePicker
