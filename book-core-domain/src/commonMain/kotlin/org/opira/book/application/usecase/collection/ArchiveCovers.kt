package org.opira.book.application.usecase.collection

import arrow.fx.coroutines.parMap
import org.opira.book.application.ports.outbound.book.ArchivedCoverFinder
import org.opira.book.application.ports.outbound.book.CoverArchiver
import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.coverSourceOf
import org.opira.book.domain.model.book.model.isStoredCoverPath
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
 * - A link already copied (a stored book or collected record keeps it as its original cover) reuses that copy: no
 *   request is sent to the source.
 * - Every other link is copied once, however many books share it.
 * - A book whose cover has a copy gets the copy's path as its cover and keeps the source's link as its original cover.
 *   Any other book is answered unchanged: its cover is not an http(s) link, its source is not switched on (no request
 *   is sent to it then), or the copy failed.
 * - Only a path of the stored-cover shape is used, whoever answered it.
 */
context(archiveCover: CoverArchiver, findCopies: ArchivedCoverFinder)
suspend fun archiveCovers(books: List<BookInfo>, copiedSources: Set<CoverSource>): List<BookInfo> {
    val links = books.mapNotNullTo(mutableSetOf()) { it.copiableLink(copiedSources) }
    if (links.isEmpty()) return books
    val paths = coverCopiesOf(links).paths
    return books.map { book ->
        val link = book.copiableLink(copiedSources)
        val path = link?.let(paths::get)
        if (link != null && path != null) book.withCopy(path = path, link = link) else book
    }
}

/**
 * The copies of some cover [links][CoverCopies.paths], by link: [reused] were found already copied (no request sent),
 * [copied] were downloaded now. A link whose copy failed is in neither.
 */
data class CoverCopies(val reused: Map<String, String>, val copied: Map<String, String>) {
    val paths: Map<String, String> get() = reused + copied
}

/**
 * The copy of each of [links] on the stack's storage. A link already copied (a stored book or collected record keeps it
 * as its original cover) reuses that copy without any request; every other link is copied once. Only a path of the
 * stored-cover shape is kept, whoever answered it. The caller chooses the links: nothing here checks the switches.
 */
context(archiveCover: CoverArchiver, findCopies: ArchivedCoverFinder)
suspend fun coverCopiesOf(links: Set<String>): CoverCopies {
    if (links.isEmpty()) return CoverCopies(emptyMap(), emptyMap())
    val known = findCopies(links).filter { (link, path) -> link in links && path.isStoredCoverPath() }
    val copied = (links - known.keys).toList()
        .parMap(concurrency = COVERS_COPIED_AT_ONCE) { link -> link to archiveCover(link) }
        .mapNotNull { (link, path) -> path?.takeIf { it.isStoredCoverPath() }?.let { link to it } }
        .toMap()
    return CoverCopies(reused = known, copied = copied)
}

/** The cover's link when it is an http(s) link to a switched-on source, or null. */
private fun BookInfo.copiableLink(copiedSources: Set<CoverSource>): String? {
    val link = cover?.trim()?.takeIf { it.isValidHttpUrl() } ?: return null
    val source = coverSourceOf(link) ?: return null
    return link.takeIf { source in copiedSources }
}

private fun BookInfo.withCopy(path: String, link: String): BookInfo = when (this) {
    is ScrapedBookInfo -> copy(cover = path, originalCover = link)
    is ApiBookInfo -> copy(cover = path, originalCover = link)
}
