package org.opira.mobile.platform

import android.Manifest.permission.CAMERA
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat.JPEG
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat.checkSelfPermission
import arrow.core.raise.catch
import java.io.ByteArrayOutputStream

actual class ImagePicker internal constructor(
    private val context: Context,
    private val galleryLauncher: ActivityResultLauncher<PickVisualMediaRequest>,
    private val cameraLauncher: ActivityResultLauncher<Void?>,
    private val cameraPermissionLauncher: ActivityResultLauncher<String>,
) {
    actual fun pickFromGallery() {
        galleryLauncher.launch(
            PickVisualMediaRequest(ImageOnly)
        )
    }

    actual fun takePhoto() {
        val granted = checkSelfPermission(
            context, CAMERA
        ) == PERMISSION_GRANTED
        if (granted) {
            cameraLauncher.launch(null)
        } else {
            cameraPermissionLauncher.launch(CAMERA)
        }
    }
}

@Composable
actual fun rememberImagePicker(onResult: (ByteArray?) -> Unit): ImagePicker {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        currentOnResult(uri?.let { context.readBytes(it) })
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        currentOnResult(bitmap?.toJpegBytes())
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) cameraLauncher.launch(null)
    }

    return remember(galleryLauncher, cameraLauncher, cameraPermissionLauncher) {
        ImagePicker(context, galleryLauncher, cameraLauncher, cameraPermissionLauncher)
    }
}

private fun Context.readBytes(uri: Uri): ByteArray? =
    catch({
        contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }) { null }

private const val DEFAULT_IMAGE_QUALITY = 90

private fun Bitmap.toJpegBytes(): ByteArray =
    ByteArrayOutputStream().use { out ->
        compress(JPEG, DEFAULT_IMAGE_QUALITY, out)
        out.toByteArray()
    }
