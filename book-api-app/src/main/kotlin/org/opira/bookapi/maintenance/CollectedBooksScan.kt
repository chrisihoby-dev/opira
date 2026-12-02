package org.opira.bookapi.maintenance

import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.model.isbnSpellings
import org.opira.bookapi.maintenance.RemovalReason.DUPLICATE_PAGE
import org.opira.bookapi.maintenance.RemovalReason.RESOLVED_WITHOUT_FAILURE
import org.opira.bookapi.maintenance.RemovalReason.RESOLVED_WITH_FAILURE
import org.opira.common.utils.normalizedPageKey
import org.opira.common.utils.scrapedBookId

private const val MILLIS_PER_SECOND = 1000L
private const val SAMPLE_SIZE = 20
private val NEWEST_LAST = compareBy<StoredRecord>({ it.savedAt }, { it.id })

private val SCAN_FIELDS = Projections.include(
    "source", "brut.bookId", "brut.isbn", "brut.detailUrl", "brut.updatedAt", "brut.createdAt",
)

/** One raw record as read from the database, before the lookups that tell whether it is resolved. */
private class Row(
    val id: ObjectId,
    val bookId: String,
    val isbn: String?,
    val savedAt: Long,
    val source: String,
    val detailUrl: String?,
)

/** The scraped records of one page, in the order they were read. [pageId] is the id the scraper now gives the page. */
private class PageGroup(val pageId: String) {
    val records = mutableListOf<StoredRecord>()
}

/**
 * Reads every raw record once, in batches, and decides what the clean-up would do. It changes nothing, so a dry run
 * is exactly this. It keeps one small object per scraped record in memory (about 100 bytes each) to group pages.
 * One instance serves one scan.
 */
internal class CollectedBooksScan(private val collections: CleanupCollections, private val batchSize: Int) {
    private val removals = mutableListOf<Removal>()
    private val pages = LinkedHashMap<String, PageGroup>()
    private var scanned = 0L
    private var unknown = 0L

    suspend fun plan(): CleanupPlan {
        val buffer = ArrayList<Document>(batchSize)
        collections.collected.find().projection(SCAN_FIELDS).collect { document ->
            buffer += document
            if (buffer.size >= batchSize) {
                classify(buffer)
                buffer.clear()
            }
        }
        if (buffer.isNotEmpty()) classify(buffer)
        return settlePages()
    }

    private suspend fun classify(documents: List<Document>) {
        val rows = documents.mapNotNull(::toRow)
        scanned += documents.size
        val storedIsbns = storedIsbns(rows)
        val failureRows = failureRowsByBookId(rows)

        rows.forEach { row ->
            val record = StoredRecord(
                id = row.id,
                bookId = row.bookId,
                isbn = row.isbn,
                savedAt = row.savedAt,
                failureRows = failureRows[row.bookId] ?: 0,
                resolved = row.isbn.isbnSpellings().any(storedIsbns::contains),
            )
            val pageUrl = row.detailUrl?.takeIf { row.source == SOURCE_SCRAP && it.isNotBlank() }
            when {
                pageUrl != null -> pages.getOrPut(normalizedPageKey(pageUrl)) { PageGroup(scrapedBookId(pageUrl)) }
                    .records += record
                record.resolved -> removals += Removal(record, record.removalReason())
                record.failureRows == 0 -> unknown++
            }
        }
    }

    private fun toRow(document: Document): Row? {
        val brut = document.get("brut", Document::class.java) ?: return null
        val bookId = brut.getString("bookId") ?: return null
        val id = document.getObjectId("_id")
        val savedAt = (brut.getDate("updatedAt") ?: brut.getDate("createdAt"))?.time
            ?: (id.timestamp * MILLIS_PER_SECOND)
        return Row(
            id = id,
            bookId = bookId,
            isbn = brut.getString("isbn"),
            savedAt = savedAt,
            source = document.getString("source").orEmpty(),
            detailUrl = brut.getString("detailUrl"),
        )
    }

    /** The ISBN spellings of this batch that belong to a valid book. */
    private suspend fun storedIsbns(rows: List<Row>): Set<String> {
        val spellings = rows.flatMapTo(HashSet()) { it.isbn.isbnSpellings() }
        if (spellings.isEmpty()) return emptySet()
        return collections.books
            .find(Filters.`in`("isbn", spellings))
            .projection(Projections.include("isbn"))
            .toList()
            .mapNotNull { it.getString("isbn") }
            .toSet()
    }

    private suspend fun failureRowsByBookId(rows: List<Row>): Map<String, Int> =
        collections.failures
            .find(Filters.`in`("bookId", rows.map { it.bookId }))
            .projection(Projections.include("bookId"))
            .toList()
            .mapNotNull { it.getString("bookId") }
            .groupingBy { it }
            .eachCount()

    private fun StoredRecord.removalReason() =
        if (failureRows > 0) RESOLVED_WITH_FAILURE else RESOLVED_WITHOUT_FAILURE

    /** Decides, page by page, which record survives, which are removed, and which failure row the page keeps. */
    private fun settlePages(): CleanupPlan {
        val rekeys = mutableListOf<Rekey>()
        var pagesMerged = 0L
        var duplicateFailureRows = 0L
        val severalIsbns = mutableListOf<String>()
        var severalIsbnsCount = 0L

        pages.values.forEach { page ->
            val winner = page.records.maxWith(NEWEST_LAST)
            val losers = page.records.filterNot { it === winner }
            losers.forEach { removals += Removal(it, DUPLICATE_PAGE) }

            if (page.records.mapNotNull { it.isbn?.trim()?.takeIf(String::isNotEmpty) }.toSet().size > 1) {
                severalIsbnsCount++
                if (severalIsbns.size < SAMPLE_SIZE) severalIsbns += page.pageId
            }

            if (winner.resolved) {
                // The page is resolved as a whole: nothing of it stays, so no failure row is kept.
                removals += Removal(winner, winner.removalReason())
                duplicateFailureRows += losers.sumOf { it.failureRows }
            } else {
                val keptFrom = winner.takeIf { it.failureRows > 0 }
                    ?: losers.filter { it.failureRows > 0 }.maxWithOrNull(NEWEST_LAST)
                duplicateFailureRows += losers.sumOf { it.failureRows } - if (keptFrom in losers) 1 else 0
                if (keptFrom == null) unknown++
                val failureFrom = keptFrom?.bookId?.takeIf { it != page.pageId }
                if (winner.bookId != page.pageId || failureFrom != null) {
                    rekeys += Rekey(winner, page.pageId, failureFrom)
                }
            }
            if (losers.isNotEmpty() || winner.bookId != page.pageId) pagesMerged++
        }

        return CleanupPlan(
            removals = removals,
            rekeys = rekeys,
            recordsScanned = scanned,
            pagesMerged = pagesMerged,
            duplicateFailureRowsRemoved = duplicateFailureRows,
            unknownRecords = unknown,
            pagesWithSeveralIsbns = severalIsbnsCount,
            sampleOfPagesWithSeveralIsbns = severalIsbns,
        )
    }
}
