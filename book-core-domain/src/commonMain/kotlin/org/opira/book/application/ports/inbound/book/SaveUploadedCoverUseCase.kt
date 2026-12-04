package org.opira.book.application.ports.inbound.book

import org.opira.book.domain.model.book.model.CoverUploadResponse

/**
 * Inbound port: saves a cover image an admin uploaded, and gives back the path a book then keeps as its cover.
 *
 * Nothing about a book changes here: the admin saves the book with that path, through the usual registration.
 */
fun interface SaveUploadedCoverUseCase {
    /**
     * @param bytes the uploaded file as received; its declared name and content type are not trusted.
     */
    suspend operator fun invoke(bytes: ByteArray): CoverUploadResponse
}
