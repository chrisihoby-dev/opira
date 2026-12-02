package org.opira.mobile.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream

private const val MAX_DIMENSION_PX = 512
private const val JPEG_QUALITY = 80

actual fun compressForAvatar(bytes: ByteArray): ByteArray {
    val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
    val scaled = scaleDown(original)
    return ByteArrayOutputStream().use { out ->
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        out.toByteArray()
    }.also {
        if (scaled !== original) scaled.recycle()
        original.recycle()
    }
}

private fun scaleDown(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w <= MAX_DIMENSION_PX && h <= MAX_DIMENSION_PX) return src
    val ratio = maxOf(w, h).toFloat() / MAX_DIMENSION_PX
    val newW = (w / ratio).toInt()
    val newH = (h / ratio).toInt()
    return src.scale(newW, newH)
}
