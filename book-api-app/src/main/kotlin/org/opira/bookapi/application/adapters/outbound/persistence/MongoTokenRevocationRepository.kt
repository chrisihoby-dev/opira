package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoRevokedToken
import org.opira.user.application.ports.outbound.auth.TokenRevocationChecker
import org.opira.user.application.ports.outbound.auth.TokenRevoker
import org.slf4j.LoggerFactory

private const val REVOKED_TOKENS_COLLECTION_NAME = "revoked_tokens"

/**
 * MongoDB adapter implementing [TokenRevoker] and [TokenRevocationChecker].
 */
class MongoTokenRevocationRepository(
    database: MongoDatabase
) : TokenRevoker, TokenRevocationChecker {

    private val collection = database.getCollection<MongoRevokedToken>(REVOKED_TOKENS_COLLECTION_NAME)
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun invoke(
        tokenHash: String,
        userId: String,
        expiresAtEpochSeconds: Long
    ) {
        runCatching {
            val record = MongoRevokedToken(
                tokenHash = tokenHash,
                userId = userId,
                expiresAt = Instant.fromEpochSeconds(expiresAtEpochSeconds)
            )
            collection.insertOne(record)
            logger.debug("Persisted revoked token for user {}", userId)
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to persist revoked token for user $userId", e)
            throw e
        }
    }

    /** Whether [tokenHash] is revoked; `null` when the database cannot answer, so the caller never mistakes an
     * outage for "not revoked". */
    override suspend fun invoke(tokenHash: String): Boolean? {
        return runCatching {
            val found = collection.find(eq(MongoRevokedToken::tokenHash.name, tokenHash)).firstOrNull()
            found != null
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to check token revocation status", e)
            null
        }
    }

    suspend fun deleteAll(): Boolean {
        return runCatching {
            collection.deleteMany(empty())
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            false
        }
    }
}
