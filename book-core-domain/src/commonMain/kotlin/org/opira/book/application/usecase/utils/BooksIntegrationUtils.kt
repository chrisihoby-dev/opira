package org.opira.book.application.usecase.utils

import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.domain.model.book.model.ProcessReportModel

/**
 * The counts of a batch of [readCount] books whose save did not fail: a book that is not saved was refused.
 * A source can give a book twice in a batch. It counts each time, saved or refused, so the counts add up to [readCount].
 */
fun buildProcessReportModel(validation: BooksValidationResult, readCount: Int): ProcessReportModel {
    val savedCount = when (validation) {
        is BooksValidationResult.ValidationSuccess -> validation.books.size
        is BooksValidationResult.PartialValidationSuccess -> validation.books.size
        is BooksValidationResult.ValidationFailure -> 0
    }
    return ProcessReportModel(
        bookProcessedCount = readCount,
        bookProcessSuccessCount = savedCount,
        bookProcessFailureCount = readCount - savedCount
    )
}
