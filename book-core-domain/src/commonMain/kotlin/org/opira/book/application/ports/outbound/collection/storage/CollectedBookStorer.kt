package org.opira.book.application.ports.outbound.collection.storage

import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos

/**
 * Outbound port for storing collected book infos and computing a processing metrics report.
 */
fun interface CollectedBookStorer {
    suspend operator fun invoke(collectedBooks: List<CollectedBookInfos>): ProcessReportModel
}
