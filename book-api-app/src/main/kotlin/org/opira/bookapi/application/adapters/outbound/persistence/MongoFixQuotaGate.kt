package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.MongoException
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.inc
import com.mongodb.client.model.Updates.setOnInsert
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.util.Date
import org.bson.Document
import org.opira.book.application.ports.outbound.errorFixer.FixQuotaGate
import org.opira.book.application.ports.outbound.errorFixer.QuotaDecision
import org.opira.book.domain.model.book.model.QuotaLimit
import org.slf4j.LoggerFactory

private const val FIX_USAGE_COLLECTION = "book_fix_usage"
private const val COUNT_FIELD = "count"
private const val EXPIRE_AT_FIELD = "expireAt"
private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val MILLIS_PER_DAY = 86_400_000L
private const val DUPLICATE_KEY_ERROR = 11_000
private const val INCREMENT_ATTEMPTS = 2

/**
 * How much the fixer may be used. Every pod shares the same counters, so these are totals for the whole service.
 *
 * @property perAdminPerMinute requests one admin may start per minute.
 * @property globalPerDay requests all admins together may start per UTC day. It protects the model spend and the
 * daily quota of the catalog APIs (Google Books allows a limited number of calls per day for a key).
 */
data class FixQuotaLimits(val perAdminPerMinute: Int, val globalPerDay: Int)

/**
 * [FixQuotaGate] that counts in MongoDB, so the limits hold across pods.
 *
 * Each window has one counter document, created and incremented by a single atomic `findOneAndUpdate` (an upsert
 * that adds one and returns the new value), so concurrent requests on different pods get distinct numbers and exactly
 * the allowed few pass. A request that is refused still counts toward its window, which is harmless. Windows are
 * fixed (calendar minute, UTC day); a TTL index removes old counters.
 */
class MongoFixQuotaGate(
    database: MongoDatabase,
    private val limits: FixQuotaLimits,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : FixQuotaGate {
    private val counters = database.getCollection<Document>(FIX_USAGE_COLLECTION)
    private val logger = LoggerFactory.getLogger(MongoFixQuotaGate::class.java)

    override suspend fun invoke(adminId: String): QuotaDecision {
        val now = nowMillis()
        val minute = now / MILLIS_PER_MINUTE
        val adminCount = increment("admin:$adminId:$minute", (minute + 2) * MILLIS_PER_MINUTE)
        if (adminCount > limits.perAdminPerMinute) {
            logger.warn("Book fix refused for an admin: {} requests in the current minute (limit {})", adminCount, limits.perAdminPerMinute)
            return QuotaDecision.Rejected(QuotaLimit.PER_ADMIN_PER_MINUTE, secondsUntil((minute + 1) * MILLIS_PER_MINUTE, now))
        }
        val day = now / MILLIS_PER_DAY
        val dayCount = increment("global:$day", (day + 2) * MILLIS_PER_DAY)
        if (dayCount > limits.globalPerDay) {
            logger.warn("Book fix refused: {} requests today across all admins (limit {})", dayCount, limits.globalPerDay)
            return QuotaDecision.Rejected(QuotaLimit.GLOBAL_PER_DAY, secondsUntil((day + 1) * MILLIS_PER_DAY, now))
        }
        return QuotaDecision.Allowed
    }

    private fun secondsUntil(boundaryMillis: Long, now: Long): Long =
        ((boundaryMillis - now + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(1)

    /** Adds one to the counter [id] (creating it) and returns the new value. */
    private suspend fun increment(id: String, expireAtMillis: Long): Long {
        val update = combine(inc(COUNT_FIELD, 1L), setOnInsert(EXPIRE_AT_FIELD, Date(expireAtMillis)))
        val options = FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)
        var attempt = 1
        while (true) {
            try {
                val updated = counters.findOneAndUpdate(eq("_id", id), update, options)
                return (updated?.get(COUNT_FIELD) as? Number)?.toLong() ?: 1L
            } catch (e: MongoException) {
                // Two pods creating the same counter at once: the loser's upsert hits the unique _id; retry once.
                if (e.code != DUPLICATE_KEY_ERROR || attempt >= INCREMENT_ATTEMPTS) throw e
                attempt++
            }
        }
    }
}
