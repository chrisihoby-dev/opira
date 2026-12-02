package org.opira.book.application.ports.outbound.errorFixer

import org.opira.book.domain.model.book.model.LookupQuery
import org.opira.book.domain.model.book.model.LookupResult

/**
 * Outbound port: finds catalog records that may describe the book in [LookupQuery] (our own catalog, Open Library,
 * Google Books...).
 *
 * It never fails the fix: a source that is down or slow is reported in [LookupResult.warnings], not thrown. The
 * results are leads only; the use case decides which ones describe the same book.
 */
fun interface BookMetadataLookup {
    suspend operator fun invoke(query: LookupQuery): LookupResult
}
