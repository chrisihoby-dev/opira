package org.opira.mobile.platform

import androidx.compose.runtime.Composable

expect class FileDownloader {
    fun downloadBook(url: String, filename: String, mimeType: String)
}

@Composable
expect fun rememberFileDownloader(): FileDownloader
