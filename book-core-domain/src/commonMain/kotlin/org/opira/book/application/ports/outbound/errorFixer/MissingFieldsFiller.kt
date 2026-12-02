package org.opira.book.application.ports.outbound.errorFixer

import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.MissingField

/**
 * Raw values a [MissingFieldsFiller] came up with. They are unverified: the use case checks every one before
 * it can reach a proposal, and ignores any field that was not asked for.
 */
sealed interface FillerResponse {
    data class Suggestion(
        val title: String? = null,
        val description: String? = null,
        val isbn: String? = null,
        val authors: List<String> = emptyList(),
    ) : FillerResponse

    data class Failure(
        val failureCode: Int,
        val error: String,
    ) : FillerResponse
}

/**
 * Outbound port: suggests values for the [missing] fields of a book (today a language model).
 *
 * [missing] holds only fields this source is allowed to fill.
 */
fun interface MissingFieldsFiller {
    suspend operator fun invoke(book: BookToFix, missing: Set<MissingField>): FillerResponse
}
