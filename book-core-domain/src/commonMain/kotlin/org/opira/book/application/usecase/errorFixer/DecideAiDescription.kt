package org.opira.book.application.usecase.errorFixer

import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.AiDescriptionVerdict
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.EnrichmentDecision
import org.opira.book.domain.model.book.model.EnrichmentSkipReason
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.missingFields
import org.opira.book.domain.model.book.model.toFixedBook

private const val MAX_TITLE_LENGTH = 200
private val PAGE_RESIDUE = listOf("read more", "show less")
private val DESCRIPTION_ONLY = setOf(MissingField.DESCRIPTION)

/**
 * The opt-in AI stage of the bulk enrichment: asks [fill] for the
 * description of [book], and only when the description is the **only** gap, so that the text decides whether the book
 * is published and nothing else is guessed. Nothing the model returns except the description is read (title, authors,
 * ISBN and cover are never taken from a model). The text must pass [checkAiDescription]. A text that passes is flagged
 * as written by a model.
 *
 * A record whose title is page residue (an over-long title, "Read more", "Show less") is skipped: the model would
 * "clean" it instead of describing a book.
 */
context(fill: MissingFieldsFiller)
suspend fun decideAiDescription(book: BookToFix): EnrichmentDecision {
    val missing = book.missingFields()
    return when {
        missing.isEmpty() -> EnrichmentDecision.Untouched(EnrichmentSkipReason.NOTHING_MISSING)
        missing != DESCRIPTION_ONLY -> EnrichmentDecision.Untouched(EnrichmentSkipReason.NOT_DESCRIPTION_ONLY)
        !book.hasUsableTitle() -> EnrichmentDecision.Untouched(EnrichmentSkipReason.INSUFFICIENT_DATA)
        else -> book.askForDescription()
    }
}

context(fill: MissingFieldsFiller)
private suspend fun BookToFix.askForDescription(): EnrichmentDecision = when (val answer = fill(this, DESCRIPTION_ONLY)) {
    is FillerResponse.Failure -> EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
    is FillerResponse.Suggestion -> {
        val text = answer.description?.trim().orEmpty()
        if (text.isEmpty()) {
            EnrichmentDecision.Untouched(EnrichmentSkipReason.AI_NO_ANSWER)
        } else {
            when (val verdict = checkAiDescription(text)) {
                is AiDescriptionVerdict.Accepted -> EnrichmentDecision.Complete(
                    book = toFixedBook().copy(description = verdict.text),
                    filled = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI)),
                )
                is AiDescriptionVerdict.Rejected ->
                    EnrichmentDecision.Untouched(EnrichmentSkipReason.AI_REJECTED, verdict.reasons)
            }
        }
    }
}

private fun BookToFix.hasUsableTitle(): Boolean {
    val own = title?.trim().orEmpty()
    return own.isNotEmpty() && own.length <= MAX_TITLE_LENGTH && PAGE_RESIDUE.none { own.lowercase().contains(it) }
}
