package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.ErrorCategory
import com.mongodb.MongoBulkWriteException
import com.mongodb.client.model.WriteModel
import com.mongodb.kotlin.client.coroutine.MongoCollection

/**
 * Runs a bulk of upserts and, when the only errors are duplicate keys, runs it once more.
 *
 * Two workers upserting the same document at the same moment can both try to insert it: the second one hits the
 * unique index. Upserts are idempotent, so the second run finds the document the first one inserted and updates it.
 * Any other error, and a duplicate key that persists on the second run, is rethrown unchanged.
 */
internal suspend fun <T : Any> MongoCollection<T>.bulkUpsertRetryingDuplicateKey(models: List<WriteModel<T>>) {
    try {
        bulkWrite(models)
    } catch (e: MongoBulkWriteException) {
        if (e.writeErrors.isEmpty() || e.writeErrors.any { it.category != ErrorCategory.DUPLICATE_KEY }) throw e
        bulkWrite(models)
    }
}
