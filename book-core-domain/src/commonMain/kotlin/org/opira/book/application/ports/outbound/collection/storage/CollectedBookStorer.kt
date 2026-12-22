package org.opira.book.application.ports.outbound.collection.storage

import org.opira.book.domain.model.book.model.ProcessReportModel
import org.opira.book.domain.model.book.scraped.CollectedBookInfos

/**
 * Outbound port for storing collected book infos.
 */
fun interface CollectedBookStorer {
    suspend operator fun invoke(collectedBooks: List<CollectedBookInfos>): StoreOutcome
}

/**
 * What became of a batch handed to [CollectedBookStorer]. The two cases ask for opposite reactions, so a caller cannot
 * take one for the other.
 */
sealed interface StoreOutcome {
    /** The store took the batch. [report] says how each item did, items refused as invalid included. */
    data class Stored(val report: ProcessReportModel) : StoreOutcome

    /**
     * The store could not be reached or refused the whole batch: nothing in it may be marked as done, or its books are
     * lost. [reason] is shown to the user.
     */
    data class NotStored(val reason: String) : StoreOutcome
}
