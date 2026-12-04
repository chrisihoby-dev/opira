package org.opira.book.application.ports.outbound.book

import org.opira.book.domain.model.book.model.CoverImage

/** What storing a cover image came to. */
sealed interface CoverSaveResult {
    /** The image is stored and served at [path], a path on our own storage that a book keeps as its cover. */
    data class Stored(val path: String) : CoverSaveResult

    /** The storage could not be reached or refused the image; [message] is for diagnostics. */
    data class Failed(val message: String) : CoverSaveResult
}

/**
 * Outbound port: stores a checked cover image and says where it is served.
 *
 * The same image stored twice must give the same path and one stored file, so a retried upload is harmless. An
 * implementation never raises: a storage error is a [CoverSaveResult.Failed].
 */
fun interface CoverImageSaver {
    suspend operator fun invoke(image: CoverImage): CoverSaveResult
}
