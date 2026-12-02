package org.opira.book.domain.model.book.model


/**
 * Aggregated counters produced by book processing pipelines (search integration, scraping, etc.).
 *
 * These counters are typically computed while streaming/paginating results and folding
 * intermediate outcomes.
 *
 * @property bookProcessedCount total number of books handled (sum of successes and failures)
 * @property bookProcessSuccessCount number of books processed successfully
 * @property bookProcessFailureCount number of books that failed validation/processing
 * @property externalErrorsCount number of external/infrastructure errors encountered
 */
data class ProcessReportModel(
    val bookProcessedCount: Int = 0,
    val bookProcessSuccessCount: Int = 0,
    val bookProcessFailureCount: Int = 0,
    val externalErrorsCount: Int = 0,
)
