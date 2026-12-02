package org.opira.book.domain.model.book.model

/**
 * Where a catalog record used as evidence comes from. The declaration order is the priority order: when two sources
 * offer the same field, the earlier one wins.
 */
enum class EvidenceSource(val label: String) {
    CATALOG("Opira catalog"),
    OPEN_LIBRARY("Open Library"),
    GOOGLE_BOOKS("Google Books"),
}

/**
 * A record found by a lookup source. It is only a lead: the use case decides whether it describes the same book
 * and which of its fields may be copied.
 *
 * @property reference the record's id at its source (a volume id, a work id, a book id), used for provenance.
 * @property matchedBySourceId true when the source found it through the id the book itself was collected under,
 * which makes it the same work by construction.
 */
data class BookCandidate(
    val source: EvidenceSource,
    val reference: String,
    val title: String? = null,
    val authors: List<String> = emptyList(),
    val isbn: String? = null,
    val description: String? = null,
    val cover: String? = null,
    val language: String? = null,
    val publishedDate: String? = null,
    val matchedBySourceId: Boolean = false,
)

/**
 * What a lookup source may search with. [isbn] is only set when it passes the checksum; [firstAuthor] is only set
 * when the stored record has an author.
 */
data class LookupQuery(
    val sourceId: String,
    val isbn: String?,
    val title: String?,
    val firstAuthor: String?,
)

/**
 * Candidates from every source that answered, and one warning per source that did not (so a lookup that is down
 * degrades the proposal instead of failing it).
 */
data class LookupResult(
    val candidates: List<BookCandidate> = emptyList(),
    val warnings: List<String> = emptyList(),
)
