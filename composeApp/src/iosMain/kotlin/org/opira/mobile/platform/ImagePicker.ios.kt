package org.opira.mobile.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

actual class ImagePicker {
    actual fun pickFromGallery() {
        // No-op on iOS stub
    }

    actual fun takePhoto() {
        // No-op on iOS stub
    }
}

@Composable
actual fun rememberImagePicker(onResult: (ByteArray?) -> Unit): ImagePicker = remember { ImagePicker() }
