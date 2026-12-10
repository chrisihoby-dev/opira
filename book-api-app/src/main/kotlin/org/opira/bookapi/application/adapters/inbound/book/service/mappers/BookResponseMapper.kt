package org.opira.bookapi.application.adapters.inbound.book.service.mappers

import arrow.core.NonEmptyList
import arrow.core.toNonEmptyListOrNull
import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DefaultDomainBaseBookError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.response.BookProcessBoth
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.BookProcessFailures
import org.opira.book.domain.model.book.response.BookProcessResponse
import org.opira.book.domain.model.book.response.BookProcessSuccess
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.book.domain.model.book.response.ExternalProcessError

private const val UNKNOWN_ERROR = "Unknown error"

/**
 * Maps a domain [BooksValidationResult] to an API-layer [BookProcessResponse].
 *
 * @param booksValidationResult The validation result from the domain use case.
 * @return [BookProcessResponse] representing full success, partial success, or failure.
 */
fun buildBookProcessResponse(booksValidationResult: BooksValidationResult): BookProcessResponse =
    when (booksValidationResult) {
        is BooksValidationResult.ValidationSuccess -> BookProcessSuccess(booksValidationResult.books.size)
        is BooksValidationResult.ValidationFailure -> mapBookErrorsToResponse()(booksValidationResult.errors)
        is BooksValidationResult.PartialValidationSuccess -> BookProcessBoth(
            bookSuccessCount = booksValidationResult.books.size,
            bookFailureCount = booksValidationResult.errors.size
        )
    }

fun toBookResponse(booksValidationResult: BooksValidationResult): BookProcessResponse =
    buildBookProcessResponse(booksValidationResult)

fun mapBookErrorsToResponse(): (NonEmptyList<BaseBookDomainError>) -> BookProcessResponse = { errors ->
    val validationErrors = errors.filterIsInstance<DomainBaseBookErrorWithId>()
    if (validationErrors.isNotEmpty()) {
        val groupedFailures = validationErrors.groupBy { it.id }.map { (id, errList) ->
            BookProcessFailure(
                bookId = id,
                errors = errList.map { DefaultBookError(it.message) }.toNonEmptyListOrNull()
                    ?: NonEmptyList(DefaultBookError(UNKNOWN_ERROR), emptyList())
            )
        }.toNonEmptyListOrNull() ?: NonEmptyList(
            BookProcessFailure("unknown", NonEmptyList(DefaultBookError(UNKNOWN_ERROR), emptyList())),
            emptyList()
        )
        BookProcessFailures(failures = groupedFailures)
    } else {
        when (val firstError = errors.head) {
            is EncounteredExternalError -> ExternalProcessError(
                error = firstError.message,
                cause = firstError.cause.orEmpty()
            )
            is DefaultDomainBaseBookError -> ExternalProcessError(
                error = firstError.message,
                cause = UNKNOWN_ERROR
            )
            is DomainBaseBookErrorWithId -> ExternalProcessError(
                error = firstError.message,
                cause = UNKNOWN_ERROR
            )
        }
    }
}
