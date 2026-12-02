package org.opira.bookapi.application.adapters.inbound.collection.service.dtos

import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.common.dtos.IntegrationProcessReport as SharedIntegrationProcessReport

typealias IntegrationProcessReport = SharedIntegrationProcessReport

/**
 * Maps domain [ProcessReportModel] to transport-level [IntegrationProcessReport].
 */
fun ProcessReportModel.toIntegrationProcessReport(): IntegrationProcessReport =
    IntegrationProcessReport(
        bookProcessedCount = this.bookProcessedCount,
        bookProcessSuccessCount = this.bookProcessSuccessCount,
        bookProcessFailureCount = this.bookProcessFailureCount,
        externalErrorsCount = this.externalErrorsCount,
    )
