package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import org.bson.Document
import org.slf4j.LoggerFactory

/**
 * Removes what is left of books that became valid: first their failure rows, then their raw collected records, so a
 * crash in between leaves a harmless raw record and never a failure row without data.
 *
 * Best effort and idempotent (several pods may run it): an error is logged, with its class and the number of ids only,
 * and swallowed, because the leftover is already resolved in `books` and the clean-up of the existing data removes it.
 */
class MongoResolvedRecordsPurger(database: MongoDatabase) {
    private val logger = LoggerFactory.getLogger(MongoResolvedRecordsPurger::class.java)

    private val failures: MongoCollection<Document> = database.getCollection<Document>("book-failures")
    private val collectedBooks: MongoCollection<Document> = database.getCollection<Document>("collected-books")

    suspend fun purge(ids: List<String>) {
        if (ids.isEmpty()) return
        try {
            failures.deleteMany(Filters.`in`("bookId", ids))
            collectedBooks.deleteMany(Filters.`in`("brut.bookId", ids))
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("Purge of resolved records failed for {} ids: {}", ids.size, e::class.simpleName)
        }
    }
}
