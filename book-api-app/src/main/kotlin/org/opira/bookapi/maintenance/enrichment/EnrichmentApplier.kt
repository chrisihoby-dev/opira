package org.opira.bookapi.maintenance.enrichment

import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.InfrastructureErrorItem
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.PageParsingErrorItem
import org.opira.book.domain.model.book.model.ValidationFailedItem
import org.opira.book.domain.model.book.model.isbnSpellings
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.bookapi.application.adapters.outbound.persistence.EnrichmentCandidate
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse

/** What the job decided to write for one record. */
internal data class Change(
    val book: FixedBook,
    val filled: Map<MissingField, FieldProvenance>,
    val complete: Boolean,
)

/** How the registration ended. */
internal enum class ApplyResult {
    /** The record is now a valid book, and its raw record and failure row are gone. */
    SAVED_AS_VALID,

    /** The accepted values are kept on the raw record; the failure row lists what is still wrong. */
    STILL_INVALID,

    /** The database could not save: the record keeps its accepted values and the next run tries again. */
    REGISTRATION_ERROR,
}

/**
 * Applies one [Change] in an order that a crash cannot make unsafe:
 * 1. log the record as it was (so the change can be undone);
 * 2. write the accepted values onto the raw record;
 * 3. register the record through [BooksRegistrationService], like an admin fix: it validates, saves a valid book, and
 *    purges the raw record and the failure row of a book that became valid. Unlike an admin fix, a record that is still
 *    invalid gets its failure row rewritten, since step 2 changed it (so the list shows only what is still missing). The
 *    origin is read from the stored record.
 *
 * Run again on the same record, it ends in the same state.
 */
internal class EnrichmentApplier(
    private val records: EnrichmentRecords,
    private val registration: BooksRegistrationService,
    private val storedIsbns: suspend (Set<String>) -> Set<String>,
    private val store: EnrichmentStore,
) {
    suspend fun apply(runId: String, candidate: EnrichmentCandidate, change: Change): ApplyResult {
        val book = change.book
        val item = candidate.item
        store.recordPending(
            LogEntry(
                runId = runId,
                bookId = item.id,
                failureId = candidate.failureId,
                complete = change.complete,
                fields = change.filled.map { (field, provenance) -> LoggedField(field, provenance.origin.name, provenance.source) },
                before = records.snapshot(item.id, candidate.failureId),
                isbn = book.isbn,
                isbnStoredBefore = book.isbn.isbnSpellings().let { it.isNotEmpty() && storedIsbns(it).isNotEmpty() },
            ),
        )
        records.applyFields(item.id, book, change.filled.keys)
        val result = when (val response = registration.registerBook(book.toRequest(item.price(), change.filled))) {
            is BookResponse.Success -> ApplyResult.SAVED_AS_VALID
            is BookResponse.Failure ->
                if (response.type == EXTERNAL_ERROR) ApplyResult.REGISTRATION_ERROR else ApplyResult.STILL_INVALID
        }
        store.markApplied(runId, item.id, savedAsValid = result == ApplyResult.SAVED_AS_VALID)
        return result
    }

    private fun ErroneousBookItem.price(): Float? = when (this) {
        is ValidationFailedItem -> price
        is PageParsingErrorItem -> price
        is InfrastructureErrorItem -> null
    }

    private fun FixedBook.toRequest(price: Float?, filled: Map<MissingField, FieldProvenance>) = BookInfosRequest(
        id = id,
        title = title,
        cover = cover,
        categories = categories,
        description = description,
        isbn = isbn,
        authors = authors,
        pageCount = pageCount,
        price = price,
        publishedDate = publishedDate,
        language = language,
        // What the job supplied is marked, so a saved book keeps whether a value came from a catalog or from a model.
        fieldOrigins = filled.entries.associate { (field, provenance) -> field.key to provenance.origin.toDto() },
        fieldSources = filled.entries.mapNotNull { (field, provenance) -> provenance.source?.let { field.key to it } }.toMap(),
    )

    private fun FieldOrigin.toDto(): AiFixFieldOrigin = when (this) {
        FieldOrigin.LOOKUP -> AiFixFieldOrigin.LOOKUP
        FieldOrigin.AI -> AiFixFieldOrigin.AI
    }
}
