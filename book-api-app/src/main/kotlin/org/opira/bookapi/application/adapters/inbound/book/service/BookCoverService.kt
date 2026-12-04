package org.opira.bookapi.application.adapters.inbound.book.service

import org.opira.book.application.ports.inbound.book.SaveUploadedCoverUseCase
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.CoverRejection
import org.opira.book.domain.model.book.model.CoverUploadResponse
import org.opira.common.dtos.BookResponse
import org.opira.common.dtos.CopiedCoverSource
import org.opira.common.dtos.CopiedCoverSourcesResponse
import org.opira.common.dtos.CoverUploadResponse as CoverUploadDto
import org.slf4j.LoggerFactory.getLogger

/** The failure type of a cover larger than the limit (answered 413). */
const val COVER_TOO_LARGE = "COVER_TOO_LARGE"

/** The same texts the web app shows for its own checks, so an admin reads one wording whichever side refused. */
internal fun CoverRejection.message(): String = when (this) {
    CoverRejection.EMPTY -> "Selected image file is empty."
    CoverRejection.TOO_LARGE -> "Image is too large (max 5 MB)."
    CoverRejection.UNSUPPORTED_FORMAT -> "Please select a valid raster image file (PNG, JPG, WEBP, or GIF). SVG is not allowed."
}

/** What uploading a cover came to, for the handler to answer. */
sealed interface CoverUploadReply {
    data class Saved(val response: CoverUploadDto) : CoverUploadReply
    data class Failed(val failure: BookResponse.Failure) : CoverUploadReply
}

/**
 * Inbound service for an admin's cover upload: delegates to [SaveUploadedCoverUseCase] and translates its answer.
 * A storage failure is logged here with its cause and answered with a generic text, so no internal detail reaches
 * the client. It also answers which [copiedSources] this stack copies covers from (the setting, none by default).
 */
class BookCoverService(
    private val saveUploadedCover: SaveUploadedCoverUseCase,
    private val copiedSources: Set<CoverSource> = emptySet(),
) {
    private val logger = getLogger(BookCoverService::class.java)

    /** The switched-on sources, in a fixed order, each with its host and terms. */
    fun copiedSources(): CopiedCoverSourcesResponse = CopiedCoverSourcesResponse(
        copiedSources.sortedBy { it.ordinal }.map { CopiedCoverSource(it.settingName, it.host, it.termsUrl) },
    )

    suspend fun upload(bytes: ByteArray): CoverUploadReply = when (val response = saveUploadedCover(bytes)) {
        is CoverUploadResponse.Saved -> CoverUploadReply.Saved(CoverUploadDto(response.path))
        is CoverUploadResponse.Rejected -> CoverUploadReply.Failed(
            BookResponse.Failure(
                type = if (CoverRejection.TOO_LARGE in response.reasons) COVER_TOO_LARGE else VALIDATION_ERROR,
                errors = response.reasons.map { it.message() },
            ),
        )
        is CoverUploadResponse.StorageFailure -> {
            logger.warn("Cover upload failed: {}", response.message)
            CoverUploadReply.Failed(
                BookResponse.Failure(type = EXTERNAL_ERROR, errors = listOf("The cover could not be stored. Try again later.")),
            )
        }
    }
}
