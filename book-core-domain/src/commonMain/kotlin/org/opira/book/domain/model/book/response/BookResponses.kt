package org.opira.book.domain.model.book.response

import arrow.core.NonEmptyList

/**
 * Marker interface for responses produced by book processing pipelines
 * (validation, persistence, external operations, etc.).
 */
sealed interface BookProcessResponse

/**
 * A lightweight error value used to describe a processing issue in a human-readable [message].
 */
data class DefaultBookError(val message: String)

/**
 * Reports a successful processing with the number of processed books.
 *
 * @property bookProcessCount number of books processed successfully
 */
data class BookProcessSuccess(val bookProcessCount: Int) : BookProcessResponse

/**
 * Reports a failure for a specific book identified by [bookId], and the list of related [errors].
 *
 * @property bookId identifier of the book that failed to process
 * @property errors non-empty list of detailed errors
 */
data class BookProcessFailure(val bookId: String, val errors: NonEmptyList<DefaultBookError>) : BookProcessResponse

/**
 * Reports an external/infrastructure error that occurred during processing (e.g., network/storage).
 *
 * @property error short error code or summary
 * @property cause underlying cause, message, or diagnostic details
 */
data class ExternalProcessError(val error: String, val cause: String) : BookProcessResponse

/**
 * Groups multiple [BookProcessFailure] entries together.
 *
 * @property failures non-empty list of failures
 */
data class BookProcessFailures(val failures: NonEmptyList<BookProcessFailure>) : BookProcessResponse

/**
 * Reports both the count of successes and failures in one response.
 *
 * @property bookSuccessCount number of books processed successfully
 * @property bookFailureCount number of books that failed
 */
data class BookProcessBoth(val bookSuccessCount: Int, val bookFailureCount: Int) : BookProcessResponse



/**
 * Result of saving validated books to persistence.
 */
sealed interface BooksOperationResponse {
    data object Success : BooksOperationResponse
    data class Failure(val errorMessage: String) : BooksOperationResponse
}
