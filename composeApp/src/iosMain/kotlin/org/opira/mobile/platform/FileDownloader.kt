package org.opira.mobile.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

actual class FileDownloader {
    actual fun downloadBook(url: String, filename: String, mimeType: String) {
        val nsUrl = NSURL(string = url)
        UIApplication.sharedApplication.openURL(nsUrl)
    }
}

@Composable
actual fun rememberFileDownloader(): FileDownloader {
    return remember { FileDownloader() }
}
