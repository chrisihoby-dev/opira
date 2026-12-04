package org.opira.book.application.ports.outbound.book

/**
 * Outbound port: copies the cover at a source's link into the stack's own storage.
 *
 * Answers the stored cover's path (the shape [org.opira.book.domain.model.book.model.isStoredCoverPath] accepts), or
 * null when the cover was not copied: the source could not be reached, refused, or sent something that is not an
 * accepted image. The caller then keeps the link. An implementation never raises for such a failure.
 */
fun interface CoverArchiver {
    suspend operator fun invoke(link: String): String?
}
