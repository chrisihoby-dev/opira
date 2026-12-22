package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "009-create-user-auth-id-index"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val USERS_COLLECTION = "users"
const val USER_AUTH_ID_INDEX = "users_auth_user_id"

/**
 * One user per auth-server account, whatever the email: the unique email index alone lets two documents share an auth
 * id when their emails differ. It also serves every lookup of a user by auth id (each sign-in, each SSO sync), which
 * until now read the whole collection.
 *
 * Applying it fails if two users already share an auth id: they would have to be merged by hand first.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0009__CreateUserAuthIdIndex {

    private val logger = LoggerFactory.getLogger(_0009__CreateUserAuthIdIndex::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the user auth id index migration...")
        database.getCollection(USERS_COLLECTION).createIndex(
            Indexes.ascending("authUserId"),
            IndexOptions().name(USER_AUTH_ID_INDEX).unique(true),
        )
        logger.info("User auth id index migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back the user auth id index migration...")
        val users = database.getCollection(USERS_COLLECTION)
        if (users.listIndexes().any { it.getString("name") == USER_AUTH_ID_INDEX }) users.dropIndex(USER_AUTH_ID_INDEX)
    }
}
