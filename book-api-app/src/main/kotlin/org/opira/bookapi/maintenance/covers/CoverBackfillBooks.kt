package org.opira.bookapi.maintenance.covers

import arrow.core.raise.catch
import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import com.mongodb.client.model.Sorts
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.conversions.Bson
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.model.CoverSource
import org.opira.book.domain.model.book.model.coverSourceOf

private const val BOOKS = "books"

/** A valid book whose cover is still a link to the source being copied. */
internal data class CoverCandidate(val bookId: String, val link: String, val originalCover: String?)

/**
 * One batch of the queue: the books to copy, and the id of the last book read, where the next batch starts. A book read
 * but not kept (its link names the source's host only in a way [coverSourceOf] refuses) still moves the cursor on.
 */
internal data class CoverBatch(val candidates: List<CoverCandidate>, val lastId: String?)

/**
 * The valid books (`books` only) whose cover is a link to one source, read in id order, and the two conditional writes
 * of the backfill. Each write changes `cover` and `originalCover` only, and only while the cover is still what the job
 * read: an admin's edit in between wins, and nothing else of the book is touched.
 */
internal class CoverBackfillBooks(database: MongoDatabase) {
    private val books: MongoCollection<Document> = database.getCollection<Document>(BOOKS)

    /** How many books link their cover to [source], wherever the queue is. */
    suspend fun countLinks(source: CoverSource): Long = books.countDocuments(linkFilter(source))

    /** Up to [size] books after [afterId] whose cover links to [source]. */
    suspend fun nextBatch(source: CoverSource, afterId: String?, size: Int): CoverBatch {
        val after = afterId?.let { catch({ ObjectId(it) }) { null } }
        val read = books.find(if (after == null) linkFilter(source) else Filters.and(linkFilter(source), Filters.gt("_id", after)))
            .projection(Projections.include("_id", "cover", "originalCover"))
            .sort(Sorts.ascending("_id"))
            .limit(size)
            .toList()
        val candidates = read.mapNotNull { doc ->
            val id = doc.objectIdHex()
            val link = doc.getString("cover")?.trim()
            if (id != null && link != null && coverSourceOf(link) == source) {
                CoverCandidate(id, link, doc.getString("originalCover"))
            } else {
                null
            }
        }
        return CoverBatch(candidates, read.lastOrNull()?.objectIdHex())
    }

    /** Sets the copy as the cover and the link as the original, while the cover is still [link]. True when done. */
    suspend fun swapToCopy(bookId: String, link: String, path: String): Boolean =
        books.updateOne(
            Filters.and(Filters.eq("_id", ObjectId(bookId)), Filters.eq("cover", link)),
            Updates.combine(Updates.set("cover", path), Updates.set("originalCover", link)),
        ).matchedCount == 1L

    /**
     * Puts [link] back as the cover and [originalBefore] back as the original, while the book still shows the copy the
     * run made. True when done; false when the book was changed since (it is then left as it is).
     */
    suspend fun swapBack(entry: CoverLogEntry): Boolean =
        books.updateOne(
            Filters.and(
                Filters.eq("_id", ObjectId(entry.bookId)),
                Filters.eq("cover", entry.path),
                Filters.eq("originalCover", entry.link),
            ),
            Updates.combine(
                Updates.set("cover", entry.link),
                entry.originalBefore?.let { Updates.set("originalCover", it) } ?: Updates.unset("originalCover"),
            ),
        ).matchedCount == 1L

    /** The book's id when it is an ObjectId, as every saved book's is; null otherwise (the book is then left alone). */
    private fun Document.objectIdHex(): String? = (get("_id") as? ObjectId)?.toHexString()

    /**
     * The books whose cover is an http(s) link to [source]'s host or one of its subdomains. The host is one of ours (a
     * [CoverSource] constant), never user input; its dots are escaped. [nextBatch] checks each link with
     * [coverSourceOf] again, the rule the integration uses.
     */
    private fun linkFilter(source: CoverSource): Bson {
        val host = source.host.replace(".", "\\.")
        return Filters.regex("cover", "^https?://([^/?#@]*\\.)?$host(:[0-9]+)?([/?#]|$)", "i")
    }
}
