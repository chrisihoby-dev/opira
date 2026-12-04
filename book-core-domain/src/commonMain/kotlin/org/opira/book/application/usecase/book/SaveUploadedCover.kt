package org.opira.book.application.usecase.book

import org.opira.book.application.ports.outbound.book.CoverImageSaver
import org.opira.book.application.ports.outbound.book.CoverSaveResult
import org.opira.book.domain.model.book.model.CoverUploadResponse
import org.opira.book.domain.model.book.model.checkCover

/**
 * Saves an uploaded cover: checks it ([checkCover]), and only then stores it. A rejected file never reaches the
 * storage.
 */
context(saveCoverImage: CoverImageSaver)
suspend fun saveUploadedCover(bytes: ByteArray): CoverUploadResponse =
    checkCover(bytes).fold(
        ifLeft = { reasons -> CoverUploadResponse.Rejected(reasons) },
        ifRight = { image ->
            when (val result = saveCoverImage(image)) {
                is CoverSaveResult.Stored -> CoverUploadResponse.Saved(result.path)
                is CoverSaveResult.Failed -> CoverUploadResponse.StorageFailure(result.message)
            }
        },
    )
