package org.opira.book.application.usecase.utils

import org.opira.book.application.ports.inbound.book.BooksValidationResult
import org.opira.book.application.ports.outbound.book.countBookErrors
import org.opira.book.domain.model.book.model.ProcessReportModel

fun buildProcessReportModel(validation: BooksValidationResult): ProcessReportModel = when (validation) {
    is BooksValidationResult.ValidationFailure -> {
        val errorCounts = countBookErrors(validation.errors)
        ProcessReportModel(
            bookProcessedCount = errorCounts.validationErrorCount + errorCounts.externalErrorCount,
            bookProcessFailureCount = errorCounts.validationErrorCount,
            externalErrorsCount = errorCounts.externalErrorCount
        )
    }
    is BooksValidationResult.ValidationSuccess -> {
        ProcessReportModel(
            bookProcessedCount = validation.books.size,
            bookProcessSuccessCount = validation.books.size
        )
    }
    is BooksValidationResult.PartialValidationSuccess -> {
        val errorCounts = countBookErrors(validation.errors)
        ProcessReportModel(
            bookProcessedCount = validation.books.size + errorCounts.validationErrorCount + errorCounts.externalErrorCount,
            bookProcessFailureCount = errorCounts.validationErrorCount,
            externalErrorsCount = errorCounts.externalErrorCount,
            bookProcessSuccessCount = validation.books.size
        )
    }
}
