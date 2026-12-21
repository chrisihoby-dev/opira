package org.opira.mobile.platform

import android.app.DownloadManager
import android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE
import android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_VIEW
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.content.IntentFilter
import android.os.Environment.DIRECTORY_DOWNLOADS
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat.RECEIVER_EXPORTED
import androidx.core.content.ContextCompat.registerReceiver
import androidx.core.net.toUri
import arrow.core.raise.catch

actual class FileDownloader(private val context: Context) {
    actual fun downloadBook(url: String, filename: String, mimeType: String) {
        try {
            val request = DownloadManager.Request(url.toUri())
                .setTitle(filename)
                .setDescription("Downloading book...")
                .setNotificationVisibility(VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(DIRECTORY_DOWNLOADS, filename)
                .setMimeType(mimeType)

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)

            // Listen for download completion to open the file automatically
            val receiver = createDownloadReceiver(downloadId, manager, mimeType)

            val filter = IntentFilter(ACTION_DOWNLOAD_COMPLETE)
            registerReceiver(
                context,
                receiver,
                filter,
                RECEIVER_EXPORTED
            )

            Toast.makeText(context, "Downloading $filename...", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(context, "Error starting download.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createDownloadReceiver(
        downloadId: Long,
        manager: DownloadManager,
        mimeType: String
    ): BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            if (id != downloadId) return

            // Unregistering twice throws; the receiver may already be gone, which is fine.
            catch({ ctx.unregisterReceiver(this) }) { }
            val uri = manager.getUriForDownloadedFile(downloadId) ?: return
            val actualMimeType = manager.getMimeTypeForDownloadedFile(downloadId) ?: mimeType
            openDownloadedFile(ctx, uri, actualMimeType)
        }
    }

    private fun openDownloadedFile(ctx: Context, uri: android.net.Uri, mimeType: String) {
        val openIntent = Intent(ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            flags = FLAG_ACTIVITY_NEW_TASK or FLAG_GRANT_READ_URI_PERMISSION
        }
        val chooserIntent = Intent.createChooser(openIntent, "Open book with...").apply {
            flags = FLAG_ACTIVITY_NEW_TASK
        }
        try {
            ctx.startActivity(chooserIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "Book saved to Downloads folder.", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(ctx, "Book saved to Downloads folder.", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
actual fun rememberFileDownloader(): FileDownloader {
    val context = LocalContext.current
    return remember { FileDownloader(context) }
}
