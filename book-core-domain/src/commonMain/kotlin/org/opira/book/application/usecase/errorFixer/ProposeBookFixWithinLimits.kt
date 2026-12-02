package org.opira.book.application.usecase.errorFixer

import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheReader
import org.opira.book.application.ports.outbound.errorFixer.FixProposalCacheWriter
import org.opira.book.application.ports.outbound.errorFixer.FixQuotaGate
import org.opira.book.application.ports.outbound.errorFixer.QuotaDecision
import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.NoProposalReason
import org.opira.book.domain.model.book.model.cacheKey

/**
 * Wraps [propose] with the operating limits: a proposal made a moment ago for the same, unchanged record is served
 * from the cache without spending quota, otherwise [adminId] must be within the usage limits before anything is
 * looked up or any model is called.
 *
 * Only answers that a retry would not improve are remembered: not failures, not a proposal made while a source was
 * down, and not "the model gave nothing usable" (the next attempt may). A hit does not touch the quota.
 */
context(gate: FixQuotaGate, cached: FixProposalCacheReader, remember: FixProposalCacheWriter)
suspend fun proposeBookFixWithinLimits(
    adminId: String,
    book: BookToFix,
    propose: suspend (BookToFix) -> BookFixResponse,
): BookFixResponse {
    val key = book.cacheKey()
    cached(key)?.let { return it }
    val decision = gate(adminId)
    if (decision is QuotaDecision.Rejected) return BookFixResponse.QuotaExceeded(decision.limit, decision.retryAfterSeconds)
    return propose(book).also { response -> if (response.worthRemembering()) remember(key, response) }
}

private fun BookFixResponse.worthRemembering(): Boolean = when (this) {
    is BookFixResponse.Success -> !proposal.degraded
    is BookFixResponse.NoProposal -> !degraded && reason != NoProposalReason.NO_USABLE_SUGGESTION
    is BookFixResponse.ExternalFailure, is BookFixResponse.QuotaExceeded -> false
}
