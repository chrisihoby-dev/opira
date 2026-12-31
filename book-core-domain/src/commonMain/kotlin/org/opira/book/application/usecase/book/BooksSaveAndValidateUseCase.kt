package org.opira.book.application.usecase.book

import arrow.core.NonEmptyList
import arrow.core.raise.catch
import arrow.core.toNonEmptyListOrNull
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.PartialValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.model.isbnSpellings
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.book.domain.model.book.scraped.BookInfo

/**
 * Validates [bookInfos], saves the valid ones, and settles the stored records of every book it decides about:
 * - a book saved without a database error is **resolved**: its failure row and raw record are purged, after the save;
 * - a book that fails validation while its ISBN is already stored on a valid book is **not re-opened**: it gets no
 *   failure row and its raw record is purged.
 *
 * The returned result is not affected by that clean-up, so the run's report still counts those failures.
 * A save that fails is returned to the caller but not stored as a failure: such a row would name no book, and would stay
 * after the books are saved on a second try.
 * The purge and the ISBN lookup are best effort: an error there never reaches the caller (a leftover is harmless,
 * and an unknown lookup means "not resolved").
 */
context(
    validateBooks: BooksValidationUseCase,
    bookEntitiesSaver: BookEntitiesSaver,
    purgeResolvedRecords: ResolvedRecordsPurger,
    validBookIsbns: ValidBookIsbnLookup,
)
suspend fun saveAndValidateBooks(
    bookInfos: List<BookInfo>,
    authorsRequired: Boolean,
    bookErrorsSaver: BookErrorsSaver,
): BooksValidationResult {
    val validation = validateBooks(bookInfos, authorsRequired)
    val validEntities = validation.getValidEntities()

    val dbErrors = if (validEntities.isEmpty()) emptyList() else saveEntities(validEntities)
    val savedIds = if (dbErrors.isEmpty()) validEntities.map { it.id } else emptyList()

    val validationErrors = validation.getValidationErrors()
    val settledIds = savedIds.toSet() + idsAlreadyValid(validationErrors, bookInfos)
    if (settledIds.isNotEmpty()) bestEffort(Unit) { purgeResolvedRecords(settledIds.toList()) }

    val errorsToStore = validationErrors.filterNot { it is DomainBaseBookErrorWithId && it.id in settledIds }
    errorsToStore.toNonEmptyListOrNull()?.let { bookErrorsSaver(it) }

    return when (validation) {
        is ValidationFailure -> validation
        else -> buildFinalResult(validEntities, dbErrors.isNotEmpty(), (validationErrors + dbErrors).toNonEmptyListOrNull())
    }
}

/**
 * Registers one book as an admin typed it.
 *
 * A refused book changes nothing: the admin gets the errors back, and the stored record and its failure row keep
 * describing what is stored, not what was typed. So a mistyped ISBN never removes a record, even when it belongs to another
 * valid book. That is the difference with [saveAndValidateBooks], made for collected books: their ISBN comes from the
 * source, and a refused one must be kept for review.
 *
 * A book saved without a database error is **resolved**: its failure row and raw record are purged after the save.
 */
context(
    validateBooks: BooksValidationUseCase,
    bookEntitiesSaver: BookEntitiesSaver,
    purgeResolvedRecords: ResolvedRecordsPurger,
)
suspend fun registerBook(bookInfo: BookInfo): BooksValidationResult {
    val validation = validateBooks(listOf(bookInfo), authorsRequired = true)
    if (validation !is ValidationSuccess) return validation

    val saveErrors = saveEntities(validation.books).toNonEmptyListOrNull()
    if (saveErrors != null) return ValidationFailure(saveErrors)

    bestEffort(Unit) { purgeResolvedRecords(validation.books.map { it.id }) }
    return validation
}

context(bookEntitiesSaver: BookEntitiesSaver)
private suspend fun saveEntities(entities: List<BookEntity>): List<BaseBookDomainError> =
    when (val saveResponse = bookEntitiesSaver(entities)) {
        is BooksOperationResponse.Success -> emptyList()
        is BooksOperationResponse.Failure -> listOf(GenericExternalError("Failed to save", saveResponse.errorMessage))
    }

/**
 * Ids of the books that failed validation although a valid book with the same ISBN is stored. Called after the save,
 * so a valid book of the same batch counts as well. A book without an ISBN is never looked up.
 */
context(validBookIsbns: ValidBookIsbnLookup)
private suspend fun idsAlreadyValid(errors: List<BaseBookDomainError>, bookInfos: List<BookInfo>): Set<String> {
    val failedIds = errors.filterIsInstance<DomainBaseBookErrorWithId>().map { it.id }.toSet()
    val spellingsById = bookInfos
        .filter { it.id in failedIds }
        .associate { it.id to it.isbn.isbnSpellings() }
        .filterValues { it.isNotEmpty() }
    if (spellingsById.isEmpty()) return emptySet()

    val stored = bestEffort(emptySet()) { validBookIsbns(spellingsById.values.flatten().toSet()) }
    return spellingsById.filterValues { spellings -> spellings.any(stored::contains) }.keys
}

/** Runs [block]; any error except cancellation gives [fallback]. For clean-up steps that must never fail a batch. */
private suspend fun <T> bestEffort(fallback: T, block: suspend () -> T): T =
    catch({ block() }) { fallback }

private fun BooksValidationResult.getValidEntities(): List<BookEntity> = when (this) {
    is ValidationSuccess -> books
    is PartialValidationSuccess -> books
    is ValidationFailure -> emptyList()
}

private fun BooksValidationResult.getValidationErrors(): List<BaseBookDomainError> = when (this) {
    is PartialValidationSuccess -> errors
    is ValidationFailure -> errors
    is ValidationSuccess -> emptyList()
}

private fun buildFinalResult(
    entities: List<BookEntity>,
    hasDbErrors: Boolean,
    allErrorsNel: NonEmptyList<BaseBookDomainError>?
): BooksValidationResult = when {
    hasDbErrors -> ValidationFailure(allErrorsNel ?: error("DB errors should not be empty"))
    allErrorsNel != null -> PartialValidationSuccess(entities, allErrorsNel)
    else -> ValidationSuccess(entities)
}
