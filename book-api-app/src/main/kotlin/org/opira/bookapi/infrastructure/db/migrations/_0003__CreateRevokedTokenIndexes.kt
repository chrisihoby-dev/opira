package org.opira.bookapi.infrastructure.db.migrations

import arrow.core.raise.catch
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexModel
import com.mongodb.client.model.IndexOptions
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.Document
import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit

private const val CHANGE_ID = "003-create-revoked-token-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val REVOKED_TOKENS_COLLECTION = "revoked_tokens"
private const val ASCENDING_INDEX_ORDER = 1
private const val TTL_EXPIRE_AFTER_SECONDS = 0L

@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0003__CreateRevokedTokenIndexes {

    private val logger = LoggerFactory.getLogger(_0003__CreateRevokedTokenIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying revoked token indexes migration...")

        val revokedTokensCollection = database.getCollection(REVOKED_TOKENS_COLLECTION)
        revokedTokensCollection.createIndexes(
            listOf(
                IndexModel(
                    Document("tokenHash", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                ),
                IndexModel(
                    Document("expiresAt", ASCENDING_INDEX_ORDER),
                    IndexOptions().expireAfter(TTL_EXPIRE_AFTER_SECONDS, TimeUnit.SECONDS)
                )
            )
        )

        logger.info("Revoked token indexes migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back revoked token indexes migration...")
        catch({
            database.getCollection(REVOKED_TOKENS_COLLECTION).dropIndexes()
        }) { logger.warn("Rolling back the revoked token indexes failed.", it) }
    }
}
