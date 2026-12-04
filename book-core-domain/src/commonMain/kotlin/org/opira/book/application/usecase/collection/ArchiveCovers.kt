package org.opira.book.application.usecase.collection

import arrow.fx.coroutines.parMap
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.coverSourceOf
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ApiBookInfo
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo

/**
 * How many covers one batch copies at a time. The archiver also limits the requests sent to each host, so a batch
 * from a single source never sends more than that host's limit.
 */
private const val COVERS_COPIED_AT_ONCE = 4

/**
 * Copies the covers of [books] whose source is in [copiedSources] into the stack's storage, and answers the books in
 * the same order.
 *
 * A copied cover's book gets the stored path as its cover and keeps the source's link as its original cover. Any other
 * book is answered unchanged: its cover is not an http(s) link, its source is not switched on (no request is sent to
 * it then), or the copy failed.
 */
context(archiveCover: CoverArchiver)
suspend fun archiveCovers(books: List<BookInfo>, copiedSources: Set<CoverSource>): List<BookInfo> =
    if (copiedSources.isEmpty()) {
        books
    } else {
        books.parMap(concurrency = COVERS_COPIED_AT_ONCE) { book -> book.withArchivedCover(copiedSources) }
    }

context(archiveCover: CoverArchiver)
private suspend fun BookInfo.withArchivedCover(copiedSources: Set<CoverSource>): BookInfo {
    val link = cover?.trim()?.takeIf { it.isValidHttpUrl() } ?: return this
    val source = coverSourceOf(link) ?: return this
    if (source !in copiedSources) return this
    val path = archiveCover(link) ?: return this
    return when (this) {
        is ScrapedBookInfo -> copy(cover = path, originalCover = link)
        is ApiBookInfo -> copy(cover = path, originalCover = link)
    }
}
