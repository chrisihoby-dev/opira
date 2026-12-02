package org.opira.bookapi.application.adapters.inbound.errorFixer.service

import org.opira.book.application.ports.inbound.errorFixer.BookErrorFixUseCase
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookFixResponse.ExternalFailure
import org.opira.book.domain.model.book.model.BookFixResponse.NoProposal
import org.opira.book.domain.model.book.model.BookFixResponse.QuotaExceeded
import org.opira.book.domain.model.book.model.BookFixResponse.Success
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FixProposal
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.QuotaLimit
import org.opira.book.domain.model.book.model.toBookToFix
import org.opira.bookapi.application.adapters.inbound.book.service.EXTERNAL_ERROR
import org.opira.common.dtos.AiFixFieldOrigin
import org.opira.common.dtos.AiFixResponse
import org.opira.common.dtos.AiFixResponse.AiFixFailureResponse
import org.opira.common.dtos.AiFixResponse.AiFixSuccessResponse
import org.opira.common.dtos.AiFixedBook
import org.opira.common.dtos.BookErrorRequest
import kotlin.time.measureTimedValue
import org.slf4j.LoggerFactory

const val NOT_FOUND_ERROR = "NOT_FOUND_ERROR"
const val NO_PROPOSAL_ERROR = "NO_PROPOSAL"
const val QUOTA_EXCEEDED_ERROR = "QUOTA_EXCEEDED"

/**
 * Proposes fixes for an erroneous book stored in the database.
 *
 * What is missing is decided from the stored record, never from what the client sends.
 */
class BookErrorFixService(
    private val bookErrorFixUseCase: BookErrorFixUseCase,
    private val erroneousBookDetailsFetcher: ErroneousBookDetailsFetcher,
) {
    private val logger = LoggerFactory.getLogger(BookErrorFixService::class.java)

    /** [adminId] is the caller; the usage limits are counted per admin. */
    suspend fun proposeFix(bookErrorRequest: BookErrorRequest, adminId: String): AiFixResponse {
        val storedBook = erroneousBookDetailsFetcher(bookErrorRequest.id)
            ?: return AiFixFailureResponse(
                failureType = NOT_FOUND_ERROR,
                error = "Erroneous book with id ${bookErrorRequest.id} not found."
            )

        val (result, elapsed) = measureTimedValue { bookErrorFixUseCase.fix(adminId, storedBook.toBookToFix()) }
        logOutcome(bookErrorRequest.id, result, elapsed.inWholeMilliseconds)
        return mapResponse(result)
    }

    /**
     * One structured line per request, for dashboards and alerts: the outcome, how long it took, how many fields
     * came from catalogs and from the AI, and what is still missing. It carries ids and counts only: never a key,
     * a prompt, or book text.
     */
    private fun logOutcome(bookId: String, result: BookFixResponse, latencyMs: Long) {
        val (outcome, detail) = when (result) {
            is Success -> "proposal" to
                "lookupFields=${result.proposal.filled.count { it.value.origin == FieldOrigin.LOOKUP }} " +
                "aiFields=${result.proposal.filled.count { it.value.origin == FieldOrigin.AI }} " +
                "stillMissing=${result.proposal.stillMissing.size} degraded=${result.proposal.degraded}"
            is NoProposal -> "no-proposal" to "reason=${result.reason} stillMissing=${result.stillMissing.size} degraded=${result.degraded}"
            is ExternalFailure -> "external-failure" to "code=${result.failureType}"
            is QuotaExceeded -> "quota-exceeded" to "limit=${result.limit} retryAfterSeconds=${result.retryAfterSeconds}"
        }
        logger.info("book-fix outcome={} book={} latencyMs={} {}", outcome, bookId, latencyMs, detail)
    }

    private fun mapResponse(result: BookFixResponse): AiFixResponse = when (result) {
        is Success -> result.proposal.toSuccessResponse()
        is NoProposal -> AiFixFailureResponse(failureType = NO_PROPOSAL_ERROR, error = result.toMessage())
        is ExternalFailure -> AiFixFailureResponse(
            failureType = EXTERNAL_ERROR,
            error = "${result.failureType} - ${result.failureMessage}",
        )
        is QuotaExceeded -> AiFixFailureResponse(
            failureType = QUOTA_EXCEEDED_ERROR,
            error = result.toMessage(),
            retryAfterSeconds = result.retryAfterSeconds,
        )
    }

    private fun QuotaExceeded.toMessage(): String {
        val who = when (limit) {
            QuotaLimit.PER_ADMIN_PER_MINUTE -> "You are sending fix requests too quickly."
            QuotaLimit.GLOBAL_PER_DAY -> "The daily allowance of fix requests has been used up."
        }
        return "$who Try again in $retryAfterSeconds seconds."
    }

    private fun FixProposal.toSuccessResponse() = AiFixSuccessResponse(
        fixedBook = AiFixedBook(
            id = book.id,
            title = book.title,
            cover = book.cover,
            categories = book.categories,
            description = book.description,
            isbn = book.isbn,
            authors = book.authors,
            pageCount = book.pageCount,
            language = book.language,
            publishedDate = book.publishedDate,
        ),
        fieldOrigins = filled.entries.associate { (field, provenance) -> field.key to provenance.origin.toDto() },
        fieldSources = filled.entries.mapNotNull { (field, provenance) -> provenance.source?.let { field.key to it } }.toMap(),
        stillMissing = stillMissing.sortedBy { it.ordinal }.map { it.key },
        warnings = warnings,
    )

    private fun NoProposal.toMessage(): String {
        val summary = when (reason) {
            NoProposalReason.NOTHING_MISSING -> "This book has no missing mandatory field, so there is nothing to fix."
            NoProposalReason.INSUFFICIENT_DATA ->
                "The record has no title and no valid ISBN, so there is nothing to search or ask about."
            NoProposalReason.NOT_FIXABLE -> "The missing fields (${stillMissing.keys()}) cannot be proposed automatically."
            NoProposalReason.NO_USABLE_SUGGESTION -> "No usable value was found for: ${stillMissing.keys()}."
        }
        return (listOf(summary) + warnings).joinToString(" ")
    }

    private fun Set<MissingField>.keys() = sortedBy { it.ordinal }.joinToString(", ") { it.key }
}


private fun FieldOrigin.toDto(): AiFixFieldOrigin = when (this) {
    FieldOrigin.LOOKUP -> AiFixFieldOrigin.LOOKUP
    FieldOrigin.AI -> AiFixFieldOrigin.AI
}
