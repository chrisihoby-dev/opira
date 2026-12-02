package org.opira.mobile.services

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.storage.storage
import kotlin.time.Clock.System.now

class PictureUploadException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class ProfilePictureUploader(supabaseClient: SupabaseClient) {

    private val bucket = supabaseClient.storage.from(BUCKET)

    suspend fun upload(bytes: ByteArray, userId: String): String {
        val path = "$FOLDER/$userId.jpg"
        bucket.upload(path, bytes) { upsert = true }
        return bucket.publicUrl(path) + "?v=${now().toEpochMilliseconds()}"
    }

    private companion object {
        const val BUCKET = "images"
        const val FOLDER = "profiles"
    }
}
