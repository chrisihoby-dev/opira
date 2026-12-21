package org.opira.book.domain.model.book.model

import arrow.core.NonEmptyList
import arrow.core.nonEmptyListOf
import arrow.core.raise.Raise
import arrow.core.raise.context.ensure
import arrow.core.raise.context.ensureNotNull
import arrow.core.raise.context.zipOrAccumulate

/** The largest cover an admin may upload: 5 MB, the limit the web app already announces. */
const val MAX_COVER_BYTES = 5 * 1024 * 1024

/** Where the stack's storage serves the objects of a public bucket, relative to the stack's own address. */
const val PUBLIC_STORAGE_PATH = "/storage/v1/object/public"

/**
 * Exactly the shape of a stored cover's path: `<PUBLIC_STORAGE_PATH>/<bucket>/<folder>/<sha256>.<extension>`, with
 * plain lowercase names (no dot, so no `..`), a 64-character lowercase hex hash, an accepted format's extension, and
 * nothing before or after (no address, query string or space).
 */
private val storedCoverPathShape = Regex(
    "^$PUBLIC_STORAGE_PATH/[a-z0-9_-]+/[a-z0-9_-]+/[0-9a-f]{64}\\." +
        "(${CoverImageFormat.entries.joinToString("|") { it.extension }})$",
)

/** True when this text is the path of a cover stored on the stack's own storage (what an admin's upload answers). */
fun String.isStoredCoverPath(): Boolean = storedCoverPathShape.matches(this)

private const val BYTE_MASK = 0xFF
private const val WEBP_TAG_OFFSET = 8

/** File signatures, one character per byte (Latin-1), so they read as the specifications write them. */
private const val JPEG_SIGNATURE = "ÿØÿ"
private const val PNG_SIGNATURE = "\u0089PNG\r\n\u001A\n"
private const val GIF87_SIGNATURE = "GIF87a"
private const val GIF89_SIGNATURE = "GIF89a"
private const val RIFF_SIGNATURE = "RIFF"
private const val WEBP_TAG = "WEBP"

/**
 * The raster formats accepted as a book cover: the same four the web app offers (no SVG, which can carry scripts).
 *
 * @property extension the file extension a stored cover gets.
 * @property mediaType the content type a stored cover is served with.
 */
enum class CoverImageFormat(val extension: String, val mediaType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
    GIF("gif", "image/gif");

    companion object {
        /**
         * The format these [bytes] really are, read from their first bytes (the file signature), or null when they
         * are none of the accepted formats. A file name or a declared content type is never trusted.
         */
        fun of(bytes: ByteArray): CoverImageFormat? = when {
            bytes.startsWith(JPEG_SIGNATURE) -> JPEG
            bytes.startsWith(PNG_SIGNATURE) -> PNG
            bytes.startsWith(GIF87_SIGNATURE) || bytes.startsWith(GIF89_SIGNATURE) -> GIF
            bytes.startsWith(RIFF_SIGNATURE) && bytes.startsWith(WEBP_TAG, at = WEBP_TAG_OFFSET) -> WEBP
            else -> null
        }
    }
}

private fun ByteArray.startsWith(signature: String, at: Int = 0): Boolean =
    size >= at + signature.length &&
        signature.indices.all { index -> (this[at + index].toInt() and BYTE_MASK) == signature[index].code }

/** Why an uploaded file is not accepted as a cover. */
enum class CoverRejection {
    /** The file has no bytes. */
    EMPTY,

    /** The file is larger than [MAX_COVER_BYTES]. */
    TOO_LARGE,

    /** The file is not a JPEG, PNG, WebP or GIF image, whatever its name says. */
    UNSUPPORTED_FORMAT,
}

/**
 * A cover image that passed [checkCover]: not empty, at most [MAX_COVER_BYTES], and of a [format] read from its bytes.
 * Only [checkCover] makes one, so holding a [CoverImage] proves the checks were done.
 */
class CoverImage internal constructor(val bytes: ByteArray, val format: CoverImageFormat)

/**
 * Checks an uploaded file as a cover. An empty file is rejected on that alone; otherwise every problem is reported
 * (too large and not an image can both apply). The problems are raised as a [NonEmptyList] of [CoverRejection].
 */
context(_: Raise<NonEmptyList<CoverRejection>>)
fun checkCover(bytes: ByteArray): CoverImage {
    ensure(bytes.isNotEmpty()) { nonEmptyListOf(CoverRejection.EMPTY) }
    return zipOrAccumulate(
        { ensure(bytes.size <= MAX_COVER_BYTES) { CoverRejection.TOO_LARGE } },
        { ensureNotNull(CoverImageFormat.of(bytes)) { CoverRejection.UNSUPPORTED_FORMAT } },
    ) { _, format -> CoverImage(bytes, format) }
}

/** What saving an uploaded cover came to. */
sealed interface CoverUploadResponse {
    /** The cover is stored; [path] is what a book keeps as its `cover` (a path on our own storage, not an address). */
    data class Saved(val path: String) : CoverUploadResponse

    /** The file is not acceptable as a cover; nothing was stored. */
    data class Rejected(val reasons: NonEmptyList<CoverRejection>) : CoverUploadResponse

    /** The storage failed; [message] is for diagnostics. */
    data class StorageFailure(val message: String) : CoverUploadResponse
}
