package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexModel
import com.mongodb.client.model.IndexOptions
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import java.util.concurrent.TimeUnit
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "004-create-book-fix-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val FIX_USAGE_COLLECTION = "book_fix_usage"
private const val FIX_CACHE_COLLECTION = "book_fix_cache"
private const val EXPIRE_AT_FIELD = "expireAt"
private const val ASCENDING_INDEX_ORDER = 1
private const val TTL_EXPIRE_AFTER_SECONDS = 0L

/**
 * Usage counters and cached proposals of the book fixer live a short time. Mongo deletes them at their `expireAt`
 * (the sweep runs about once a minute, so readers also check `expireAt` themselves).
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0004__CreateBookFixIndexes {

    private val logger = LoggerFactory.getLogger(_0004__CreateBookFixIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying book fixer TTL indexes migration...")
        listOf(FIX_USAGE_COLLECTION, FIX_CACHE_COLLECTION).forEach { name ->
            database.getCollection(name).createIndexes(
                listOf(
                    IndexModel(
                        Document(EXPIRE_AT_FIELD, ASCENDING_INDEX_ORDER),
                        IndexOptions().expireAfter(TTL_EXPIRE_AFTER_SECONDS, TimeUnit.SECONDS),
                    ),
                ),
            )
        }
        logger.info("Book fixer TTL indexes migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back book fixer TTL indexes migration...")
        listOf(FIX_USAGE_COLLECTION, FIX_CACHE_COLLECTION).forEach { name ->
            runCatching { database.getCollection(name).dropIndexes() }
                .onFailure { logger.warn("Rolling back the book fixer TTL indexes of {} failed.", name, it) }
        }
    }
}
