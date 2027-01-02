package org.opira.bookapi.application.adapters.inbound.collection.service

import org.opira.book.application.ports.inbound.collection.CollectedBooksIntegrationUseCase
import org.opira.book.application.ports.inbound.collection.IntegrationOutcome
import org.opira.book.application.ports.inbound.collection.invoke
import org.opira.book.domain.model.book.scraped.CollectionType
import org.opira.bookapi.application.adapters.inbound.collection.service.mappers.bookFromScrap
import org.opira.common.dtos.CollectedBookDto
import org.slf4j.LoggerFactory

/**
 * Service that triggers integration workflows for books collected via scraping or external APIs.
 */
class IntegrationProcessService(
    private val integrate: CollectedBooksIntegrationUseCase,
) {
    private val logger = LoggerFactory.getLogger(IntegrationProcessService::class.java)

    /**
     * Launches the collected books integration workflow.
     *
     * @param source the source of the books (e.g. "API" or "SCRAP")
     * @param collectedBookDtos list of books scraped by external tools or fetched by API
     * @return what became of the batch
     */
    suspend fun triggerCollectedBooksProcess(
        source: String,
        collectedBookDtos: List<CollectedBookDto>
    ): IntegrationOutcome {
        logger.info("========== STARTING Collected books Process for $source ==========")
        val type = if (source.equals(CollectionType.API.name, ignoreCase = true)) CollectionType.API else CollectionType.SCRAPE
        val outcome = integrate(collectedBookDtos.map(::bookFromScrap), type)
        when (outcome) {
            is IntegrationOutcome.Integrated -> {
                val report = outcome.report
                logger.info(
                    "Process report: processed=${report.bookProcessedCount}, success=${report.bookProcessSuccessCount}, failures=${report.bookProcessFailureCount}, externalErrors=${report.externalErrorsCount}"
                )
                logger.info("========== COMPLETED  Collected books Process for $source ==========")
            }
            IntegrationOutcome.NotSaved ->
                logger.error("The books of a batch of {} items were not saved: the batch is refused, to be sent again", collectedBookDtos.size)
        }
        return outcome
    }
}
