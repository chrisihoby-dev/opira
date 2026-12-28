package org.opira.book.application.ports.outbound.errorFixer

import arrow.core.NonEmptyList
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.ErroneousBookItem

/**
 * Outbound port for persisting domain validation and integration errors.
 */
fun interface BookErrorsSaver {
    suspend operator fun invoke(bookErrors: NonEmptyList<BaseBookDomainError>)
}

/**
 * Outbound port for fetching details of an erroneous book by ID.
 */
fun interface ErroneousBookDetailsFetcher {
    suspend operator fun invoke(id: String): ErroneousBookItem?
}
