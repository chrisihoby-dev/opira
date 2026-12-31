package org.opira.book.application.ports.inbound.book

import arrow.core.NonEmptyList
import org.opira.book.application.ports.outbound.errorFixer.BookErrorsSaver
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.scraped.BookInfo

/**
 * Result of validating a collection of book info models against domain invariants.
 */
sealed interface BooksValidationResult {
    /** All books passed validation successfully. */
    data class ValidationSuccess(val books: List<BookEntity>) : BooksValidationResult

    /** All candidate books failed validation. */
    data class ValidationFailure(val errors: NonEmptyList<BaseBookDomainError>) : BooksValidationResult

    /** Some books were valid while others encountered domain errors. */
    data class PartialValidationSuccess(
        val books: List<BookEntity>,
        val errors: NonEmptyList<BaseBookDomainError>
    ) : BooksValidationResult
}

/**
 * Inbound port for validating books and persisting any validation errors via [BookErrorsSaver].
 */
fun interface BooksValidationStorageUseCase {
    suspend operator fun invoke(
        bookInfos: List<BookInfo>,
        authorsRequired: Boolean,
        bookErrorsSaver: BookErrorsSaver
    ): BooksValidationResult
}

/**
 * Inbound port for registering one edited book: a valid one is saved, a refused one comes back with its errors.
 */
fun interface BookRegistrationUseCase {
    suspend operator fun invoke(bookInfo: BookInfo): BooksValidationResult
}

/**
 * Inbound port for validating book items without direct persistence side effects.
 */
fun interface BooksValidationUseCase {
    suspend operator fun invoke(
        bookInfos: List<BookInfo>,
        authorsRequired: Boolean
    ): BooksValidationResult
}
