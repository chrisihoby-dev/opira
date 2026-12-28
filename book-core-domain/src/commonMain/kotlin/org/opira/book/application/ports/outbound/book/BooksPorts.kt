package org.opira.book.application.ports.outbound.book

import arrow.core.NonEmptyList
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.response.BooksOperationResponse

/**
 * Outbound port for saving validated book entities, one per ISBN. The content of a book already stored is replaced,
 * but an implementation must keep what the saved book does not bring:
 * - its origin (source, page address, download links), unless the saved book carries a page address or download links;
 * - its original cover link, when the saved book has a copied cover and no original.
 *
 * Several workers can save the same book at once, so each book is updated in one atomic write, never read, changed and
 * written back.
 */
fun interface BookEntitiesSaver {
    suspend operator fun invoke(books: List<BookEntity>): BooksOperationResponse
}

/**
 * Outbound port that cleans up after books became valid: it removes the failure rows, then the raw collected
 * records, of these book ids. Idempotent, so it is safe to call from several pods.
 *
 * Best effort: a leftover is harmless (the book is already valid in `books`), so an implementation must not make
 * the caller fail. The use case still guards the call.
 */
fun interface ResolvedRecordsPurger {
    suspend operator fun invoke(ids: List<String>)
}

/**
 * Outbound port that answers which of these ISBN spellings are already stored on a valid book.
 *
 * Best effort: when the answer is unknown it must return an empty set (nothing is resolved), never raise.
 */
fun interface ValidBookIsbnLookup {
    suspend operator fun invoke(isbns: Set<String>): Set<String>
}

/**
 * Summary count of validation and external book domain errors.
 */
data class BookErrorsCount(
    val validationErrorCount: Int,
    val externalErrorCount: Int
)

/**
 * Counts distinct validation error book identifiers and external errors in a single pass.
 *
 * @param errors Non-empty list of domain errors.
 * @return A [BookErrorsCount] containing the validation and external error counts.
 */
fun countBookErrors(errors: NonEmptyList<BaseBookDomainError>): BookErrorsCount {
    var validationCount = 0
    var externalCount = 0
    val distinctValidationIds = mutableSetOf<String>()

    errors.forEach { error ->
        when (error) {
            is DomainBaseBookErrorWithId -> {
                if (distinctValidationIds.add(error.id)) {
                    validationCount++
                }
            }
            else -> {
                externalCount++
            }
        }
    }

    return BookErrorsCount(
        validationErrorCount = validationCount,
        externalErrorCount = externalCount
    )
}
