package org.opira.book.application.usecase.book

import arrow.core.NonEmptyList
import arrow.core.raise.ExperimentalRaiseAccumulateApi
import arrow.core.raise.accumulate
import arrow.core.raise.fold
import arrow.core.toNonEmptyListOrNull
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.PartialValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.entity.createBookEntityFromCollectedBook
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.scraped.BookInfo

/** What checking one collected book came to. */
private sealed interface CheckedBook {
    data class Valid(val book: BookEntity) : CheckedBook
    data class Invalid(val errors: NonEmptyList<BaseBookDomainError>) : CheckedBook
}

/**
 * Checks each book on its own. Every error carries its book's id, so the errors of all invalid books are returned
 * as one list.
 */
@OptIn(ExperimentalRaiseAccumulateApi::class)
fun validateBooks(
    bookInfos: List<BookInfo>,
    authorsRequired: Boolean,
): BooksValidationResult {
    val checkedBooks = bookInfos.map { bookInfo ->
        fold(
            block = { accumulate { createBookEntityFromCollectedBook(bookInfo, authorsRequired) } },
            recover = { errors -> CheckedBook.Invalid(errors) },
            transform = { book -> CheckedBook.Valid(book) },
        )
    }
    val validBooks = checkedBooks.filterIsInstance<CheckedBook.Valid>().map { it.book }
    val errors = checkedBooks.filterIsInstance<CheckedBook.Invalid>().flatMap { it.errors }.toNonEmptyListOrNull()

    return when {
        errors == null -> ValidationSuccess(validBooks)
        validBooks.isEmpty() -> ValidationFailure(errors)
        else -> PartialValidationSuccess(validBooks, errors)
    }
}
