package org.opira.bookapi.application.adapters.inbound.collection.service

import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.inbound.collection.invoke
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.IntegrationProcessReport
import org.opira.bookapi.application.adapters.inbound.collection.service.dtos.toIntegrationProcessReport
import org.opira.bookapi.application.adapters.inbound.collection.service.mappers.bookFromScrap
import org.opira.common.dtos.CollectedBookDto
import org.slf4j.LoggerFactory

/**
 * Service that triggers integration workflows for books collected via scraping or external APIs.
 */
class IntegrationProcessService(
    private val scrapUseCase: CollectedBooksIntegrationUseCase,
    private val apiUseCase: CollectedBooksIntegrationUseCase,
) {
    private val logger = LoggerFactory.getLogger(IntegrationProcessService::class.java)

    /**
     * Launches the collected books integration workflow.
     *
     * @param source the source of the books (e.g. "API" or "SCRAP")
     * @param collectedBookDtos list of books scraped by external tools or fetched by API
     * @return the integration process report
     */
    suspend fun triggerCollectedBooksProcess(
        source: String,
        collectedBookDtos: List<CollectedBookDto>
    ): IntegrationProcessReport {
        logger.info("========== STARTING Collected books Process for $source ==========")
        val useCase = if (source.equals("API", ignoreCase = true)) apiUseCase else scrapUseCase
        val report = useCase(collectedBookDtos.map(::bookFromScrap))
        logger.info(
            "Process report: processed=${report.bookProcessedCount}, success=${report.bookProcessSuccessCount}, failures=${report.bookProcessFailureCount}, externalErrors=${report.externalErrorsCount}"
        )
        logger.info("========== COMPLETED  Collected books Process for $source ==========")

        return report.toIntegrationProcessReport()
    }
}
