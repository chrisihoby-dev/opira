package org.opira.book.application.usecase.errorFixer

import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.application.ports.outbound.errorFixer.FillerResponse
import org.opira.book.application.ports.outbound.errorFixer.MissingFieldsFiller
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookFixResponse.ExternalFailure
import org.opira.book.domain.model.book.model.BookFixResponse.NoProposal
import org.opira.book.domain.model.book.model.BookFixResponse.Success
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.LookupResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.hasIdentifyingData
import org.opira.book.domain.model.book.model.isProjectGutenbergRecord
import org.opira.book.domain.model.book.model.missingFields
import org.opira.book.domain.model.book.model.toBookToFix
import org.opira.book.domain.model.book.model.toFixedBook
import org.opira.book.domain.model.book.model.toLookupQuery
import org.opira.book.domain.model.book.model.toValidIsbnOrNull

private const val COVER_NOT_FOUND =
    "Cover not found: no catalog record had a cover for this book, and a cover is never taken from a language model."
private const val GUTENBERG_AUTHORS_NOT_PROPOSED =
    "Authors not proposed: many Project Gutenberg works are anonymous, so a missing author is often correct."

/**
 * Proposes fixes for the mandatory fields that are missing from the stored [book].
 *
 * Pipeline: re-check the stored record (never trust what the client says is wrong), look the book up in catalogs
 * ([lookup]) and copy what matches, then ask [fill] only for what is still missing, and verify every value.
 * Invalid values are dropped one by one, so a partly-correct answer still yields a proposal and the admin edits
 * the rest. Evidence beats the model: a value found in a catalog is never replaced by one a model wrote.
 *
 * The result is a proposal only; nothing is stored here.
 */
context(lookup: BookMetadataLookup, fill: MissingFieldsFiller)
suspend fun proposeBookFix(book: BookToFix): BookFixResponse {
    val plan = when (val triage = triage(book)) {
        is Triage.Stop -> return triage.response
        is Triage.Proceed -> triage
    }
    val draft = Draft(book, plan)
    draft.applyEvidence(lookup(book.toLookupQuery()))
    val toAsk = plan.fixable - draft.filled.keys - MissingField.COVER
    val failure = if (toAsk.isEmpty()) null else draft.askModel(toAsk)
    return failure ?: draft.toResponse(nothingAsked = toAsk.isEmpty())
}

/** The outcome of re-checking the stored record: either an answer right away, or what is worth working on. */
private sealed interface Triage {
    class Stop(val response: BookFixResponse) : Triage

    /** [missing] fails the presence rules; [fixable] is the part of it a source may fill. */
    class Proceed(val missing: Set<MissingField>, val fixable: Set<MissingField>, val warnings: MutableList<String>) : Triage
}

private fun triage(book: BookToFix): Triage {
    val missing = book.missingFields()
    val warnings = mutableListOf<String>()
    val skipAuthors = MissingField.AUTHORS in missing && book.isProjectGutenbergRecord()
    if (skipAuthors) warnings += GUTENBERG_AUTHORS_NOT_PROPOSED
    val fixable = if (skipAuthors) missing - MissingField.AUTHORS else missing
    return when {
        missing.isEmpty() -> Triage.Stop(NoProposal(NoProposalReason.NOTHING_MISSING, emptySet()))
        !book.hasIdentifyingData() -> Triage.Stop(NoProposal(NoProposalReason.INSUFFICIENT_DATA, missing))
        fixable.isEmpty() -> Triage.Stop(NoProposal(NoProposalReason.NOT_FIXABLE, missing, warnings))
        else -> Triage.Proceed(missing, fixable, warnings)
    }
}

/** The stored book plus the verified values found so far, each with where it came from. */
private class Draft(private val book: BookToFix, private val plan: Triage.Proceed) {
    var fixed: FixedBook = book.toFixedBook()
        private set
    val filled = mutableMapOf<MissingField, FieldProvenance>()
    private var degraded = false

    private fun set(field: MissingField, provenance: FieldProvenance, apply: (FixedBook) -> FixedBook) {
        fixed = apply(fixed)
        filled[field] = provenance
    }

    /** Copies the values catalog candidates can vouch for, and tells the reviewer when no cover was found. */
    fun applyEvidence(found: LookupResult) {
        plan.warnings += found.warnings
        if (found.warnings.isNotEmpty()) degraded = true
        book.evidenceFor(plan.fixable, book.acceptedCandidates(found.candidates))
            .forEach { (field, evidence) -> set(field, evidence.provenance, evidence.apply) }
        if (MissingField.COVER in plan.fixable && MissingField.COVER !in filled) plan.warnings += COVER_NOT_FOUND
    }

    /**
     * Asks the model for the [asked] fields, given everything found so far. Returns a failure only when nothing was
     * found at all; otherwise a failed model step is a warning and the evidence is still proposed.
     */
    context(fill: MissingFieldsFiller)
    suspend fun askModel(asked: Set<MissingField>): ExternalFailure? {
        when (val answer = fill(fixed.toBookToFix(book.detailUrl), asked)) {
            is FillerResponse.Suggestion -> applyModelAnswer(asked, answer)
            is FillerResponse.Failure -> {
                if (filled.isEmpty()) return ExternalFailure(answer.failureCode.toString(), answer.error)
                degraded = true
                plan.warnings += "The AI step failed (${answer.error}); the fields it would have filled are still missing."
            }
        }
        return null
    }

    /** Verifies what the model wrote and keeps the valid values, flagged as AI. */
    private fun applyModelAnswer(asked: Set<MissingField>, answer: FillerResponse.Suggestion) {
        val ai = FieldProvenance(FieldOrigin.AI)
        if (MissingField.TITLE in asked) answer.title.cleaned()?.let { set(MissingField.TITLE, ai) { book -> book.copy(title = it) } }
        if (MissingField.DESCRIPTION in asked) {
            answer.description.cleaned()?.let { set(MissingField.DESCRIPTION, ai) { book -> book.copy(description = it) } }
        }
        if (MissingField.AUTHORS in asked) {
            answer.authors.mapNotNull { it.cleaned() }.takeIf { it.isNotEmpty() }
                ?.let { set(MissingField.AUTHORS, ai) { book -> book.copy(authors = it) } }
        }
        if (MissingField.ISBN in asked) {
            val suggested = answer.isbn.cleaned()
            val valid = suggested?.toValidIsbnOrNull()
            when {
                valid != null -> set(MissingField.ISBN, ai) { book -> book.copy(isbn = valid) }
                suggested != null -> plan.warnings += "ISBN rejected: \"$suggested\" is not a valid ISBN-10 or ISBN-13."
            }
        }
    }

    fun toResponse(nothingAsked: Boolean): BookFixResponse = when {
        filled.isNotEmpty() ->
            Success(FixProposal(fixed, filled, plan.missing - filled.keys, plan.warnings, degraded))
        nothingAsked -> NoProposal(NoProposalReason.NOT_FIXABLE, plan.missing, plan.warnings, degraded)
        else -> NoProposal(NoProposalReason.NO_USABLE_SUGGESTION, plan.missing, plan.warnings, degraded)
    }
}

private fun String?.cleaned(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
