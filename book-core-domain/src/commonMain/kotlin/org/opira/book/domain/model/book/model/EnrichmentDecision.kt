package org.opira.book.domain.model.book.model

import org.opira.book.domain.model.book.model.BookFixResponse.ExternalFailure
import org.opira.book.domain.model.book.model.BookFixResponse.NoProposal
import org.opira.book.domain.model.book.model.BookFixResponse.QuotaExceeded
import org.opira.book.domain.model.book.model.BookFixResponse.Success

/** Why a bulk enrichment left a record as it was. */
enum class EnrichmentSkipReason {
    /** The stored record already passes the presence checks. */
    NOTHING_MISSING,

    /** The record has neither a title nor a valid ISBN, so no source can be asked about it. */
    INSUFFICIENT_DATA,

    /** The sources answered, but nothing they offered passed verification (or nothing is fillable). */
    NO_MATCH,

    /** A source was unavailable, so a later run could find more. */
    SOURCE_UNAVAILABLE,

    /** AI stage: the record lacks more than a description, so an AI text would not decide its publication. */
    NOT_DESCRIPTION_ONLY,

    /** AI stage: the model had nothing to say about the book (the right answer for most obscure books). */
    AI_NO_ANSWER,

    /** AI stage: the model answered, but the text broke at least one rule (see [AiDescriptionRejection]). */
    AI_REJECTED,
}

/**
 * What a bulk enrichment does with one erroneous record.
 * It is a decision only: nothing is stored here.
 */
sealed interface EnrichmentDecision {
    /** Every mandatory field is now present: the record can be registered as a valid book. */
    data class Complete(val book: FixedBook, val filled: Map<MissingField, FieldProvenance>) : EnrichmentDecision

    /** Some fields were found, others are still missing: the accepted values are kept, the record stays in the list. */
    data class Partial(
        val book: FixedBook,
        val filled: Map<MissingField, FieldProvenance>,
        val stillMissing: Set<MissingField>,
    ) : EnrichmentDecision

    /** Nothing was accepted. [rejections] says which rules refused an AI text, when that is why. */
    data class Untouched(
        val reason: EnrichmentSkipReason,
        val rejections: Set<AiDescriptionRejection> = emptySet(),
    ) : EnrichmentDecision
}

/** Maps the outcome of a fix proposal to what the bulk job does with the record. */
fun BookFixResponse.toEnrichmentDecision(): EnrichmentDecision = when (this) {
    is Success ->
        if (proposal.stillMissing.isEmpty()) {
            EnrichmentDecision.Complete(proposal.book, proposal.filled)
        } else {
            EnrichmentDecision.Partial(proposal.book, proposal.filled, proposal.stillMissing)
        }
    is NoProposal -> EnrichmentDecision.Untouched(
        when (reason) {
            NoProposalReason.NOTHING_MISSING -> EnrichmentSkipReason.NOTHING_MISSING
            NoProposalReason.INSUFFICIENT_DATA -> EnrichmentSkipReason.INSUFFICIENT_DATA
            NoProposalReason.NOT_FIXABLE, NoProposalReason.NO_USABLE_SUGGESTION ->
                if (degraded) EnrichmentSkipReason.SOURCE_UNAVAILABLE else EnrichmentSkipReason.NO_MATCH
        },
    )
    is ExternalFailure, is QuotaExceeded -> EnrichmentDecision.Untouched(EnrichmentSkipReason.SOURCE_UNAVAILABLE)
}
