package org.opira.book.application.ports.outbound.errorFixer

import org.opira.book.domain.model.book.model.BookFixResponse
import org.opira.book.domain.model.book.model.QuotaLimit

/** The answer of the quota gate. */
sealed interface QuotaDecision {
    data object Allowed : QuotaDecision

    /** @property retryAfterSeconds how long until the limit lets another request through. */
    data class Rejected(val limit: QuotaLimit, val retryAfterSeconds: Long) : QuotaDecision
}

/**
 * Outbound port: counts one request by [adminId] against the usage limits and says whether it may proceed.
 *
 * Implementations must keep the counters where every instance of the service sees them, because the service runs
 * as several replicas and a per-replica counter would multiply every limit by the number of replicas.
 */
fun interface FixQuotaGate {
    suspend operator fun invoke(adminId: String): QuotaDecision
}

/** Outbound port: a proposal remembered for a short time, so a repeated click does not look everything up again. */
fun interface FixProposalCacheReader {
    suspend operator fun invoke(key: String): BookFixResponse?
}

/** Outbound port: remembers [response] under [key] for a short time. */
fun interface FixProposalCacheWriter {
    suspend operator fun invoke(key: String, response: BookFixResponse)
}
