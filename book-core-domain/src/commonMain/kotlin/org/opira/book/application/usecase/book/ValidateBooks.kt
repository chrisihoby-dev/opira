package org.opira.book.application.usecase.book

import arrow.core.toNonEmptyListOrNull
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.inbound.book.BooksValidationResult.PartialValidationSuccess
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationFailure
import org.opira.book.application.ports.inbound.book.BooksValidationResult.ValidationSuccess
import org.opira.book.application.usecase.utils.mapWithFailuresAndSuccessAccumulation
import org.opira.book.domain.model.book.entity.createBookEntityFromCollectedBook
import org.opira.book.domain.model.book.scraped.BookInfo

fun validateBooks(
    bookInfos: List<BookInfo>,
    authorsRequired: Boolean,
): BooksValidationResult {
    val (lefts, validEntities) = bookInfos.mapWithFailuresAndSuccessAccumulation { book ->
        createBookEntityFromCollectedBook(book, authorsRequired)
    }

    val validationErrors = lefts.flatMap { it.toList() }
    val validationErrorsNel = validationErrors.toNonEmptyListOrNull()

    return when {
        validationErrorsNel != null && validEntities.isEmpty() -> {
            ValidationFailure(validationErrorsNel)
        }
        validationErrorsNel != null -> {
            PartialValidationSuccess(validEntities, validationErrorsNel)
        }
        else -> {
            ValidationSuccess(validEntities)
        }
    }
}
