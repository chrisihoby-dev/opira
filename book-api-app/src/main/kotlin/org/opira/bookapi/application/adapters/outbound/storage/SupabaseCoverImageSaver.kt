package org.opira.bookapi.application.adapters.outbound.storage

import io.github.jan.supabase.storage.BucketApi
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.domain.model.book.model.CoverImage
import org.opira.book.domain.model.book.model.PUBLIC_STORAGE_PATH
import org.opira.common.utils.sha256Hex
import org.slf4j.LoggerFactory.getLogger

/**
 * Stores checked cover images in a public Supabase Storage [bucket] (`images` in the stack), under [folder]
 * (`books-cover`), with the book API's service-role key.
 *
 * - The object is named after its content, `<folder>/<sha256 of the bytes>.<extension>`: the same image is stored
 *   once, and storing it again (`upsert`) changes nothing.
 * - It is served with the content type of the format read from its bytes, never one a client declared.
 * - The answer is a path, `/storage/v1/object/public/<bucket>/<object>`, never a full address: the web app loads it
 *   from its own origin, and the mobile app puts its own stack address in front. The domain accepts exactly this
 *   shape as a cover (`isStoredCoverPath`), so bucket and folder names stay plain lowercase.
 * - No SDK error leaves this class: a failure is a [CoverSaveResult.Failed].
 */
class SupabaseCoverImageSaver(private val bucket: BucketApi, private val folder: String) {
    private val logger = getLogger(SupabaseCoverImageSaver::class.java)

    suspend fun save(image: CoverImage): CoverSaveResult {
        val objectName = "$folder/${sha256Hex(image.bytes)}.${image.format.extension}"
        return try {
            bucket.upload(objectName, image.bytes) {
                upsert = true
                contentType = ContentType.parse(image.format.mediaType)
            }
            CoverSaveResult.Stored("$PUBLIC_STORAGE_PATH/${bucket.bucketId}/$objectName")
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("Could not store cover {} in bucket {}: {}", objectName, bucket.bucketId, e.javaClass.simpleName)
            CoverSaveResult.Failed("Could not store the cover (${e.javaClass.simpleName}).")
        }
    }
}
