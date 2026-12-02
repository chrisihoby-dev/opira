package org.opira.bookapi.application.adapters.outbound.lookup

import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.BookCandidate
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.EvidenceSource
import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.toIsbn13OrNull

/**
 * Looks in our own valid books for the exact ISBN of the record. No title matching: it was measured at about 2
 * extra fields in 100 books on top of Google Books and Open Library, with wrong-work and wrong-edition risks.
 * The ISBN index makes each probe a point read; only ISBNs stored in the same plain form are found.
 */
internal class CatalogIsbnLookup(
    private val findBookByIsbn: suspend (String) -> BookItem?,
) : BookMetadataLookup {

    override suspend fun invoke(query: LookupQuery): LookupResult {
        val isbn = query.isbn ?: return LookupResult()
        val spellings = listOfNotNull(isbn, isbn.toIsbn13OrNull()).distinct()
        val book = spellings.firstNotNullOfOrNull { findBookByIsbn(it) } ?: return LookupResult()
        return LookupResult(
            listOf(
                BookCandidate(
                    source = EvidenceSource.CATALOG,
                    reference = book.id,
                    title = book.title,
                    authors = book.authors,
                    isbn = book.isbn,
                    description = book.description,
                    cover = book.cover,
                    language = book.language,
                    publishedDate = book.publishedDate,
                ),
            ),
        )
    }
}
