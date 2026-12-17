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

private const val CHANGE_ID = "002-create-user-and-notification-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val USER_PRESENCE_COLLECTION = "user_presence"
private const val NOTIFICATIONS_COLLECTION = "notifications"
private const val NOTIFICATION_SETTINGS_COLLECTION = "notification_settings"
private const val USERS_COLLECTION = "users"

private const val ASCENDING_INDEX_ORDER = 1
private const val DESCENDING_INDEX_ORDER = -1
private const val HEARTBEAT_TTL_SECONDS = 120L

@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0002__CreateUserAndNotificationIndexes {

    private val logger = LoggerFactory.getLogger(_0002__CreateUserAndNotificationIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying user and notification indexes migration...")

        // 1. User presence collection indexes
        val userPresenceCollection = database.getCollection(USER_PRESENCE_COLLECTION)
        userPresenceCollection.createIndexes(
            listOf(
                IndexModel(
                    Document("userId", ASCENDING_INDEX_ORDER)
                        .append("connectionId", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                ),
                IndexModel(Document("userId", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document("lastHeartbeat", ASCENDING_INDEX_ORDER),
                    IndexOptions().expireAfter(HEARTBEAT_TTL_SECONDS, TimeUnit.SECONDS)
                )
            )
        )

        // 2. Notifications collection indexes
        val notificationsCollection = database.getCollection(NOTIFICATIONS_COLLECTION)
        notificationsCollection.createIndexes(
            listOf(
                IndexModel(
                    Document("userId", ASCENDING_INDEX_ORDER)
                        .append("timestamp", DESCENDING_INDEX_ORDER)
                ),
                IndexModel(
                    Document("userId", ASCENDING_INDEX_ORDER)
                        .append("notificationId", ASCENDING_INDEX_ORDER)
                ),
                IndexModel(
                    Document("userId", ASCENDING_INDEX_ORDER)
                        .append("isRead", ASCENDING_INDEX_ORDER)
                )
            )
        )

        // 3. Notification settings collection indexes
        val notificationSettingsCollection = database.getCollection(NOTIFICATION_SETTINGS_COLLECTION)
        notificationSettingsCollection.createIndexes(
            listOf(
                IndexModel(
                    Document("userId", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                )
            )
        )

        // 4. Users collection indexes
        val usersCollection = database.getCollection(USERS_COLLECTION)
        usersCollection.createIndexes(
            listOf(
                IndexModel(
                    Document("email", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                ),
                IndexModel(
                    Document("username", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                )
            )
        )

        logger.info("User and notification indexes migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back user and notification indexes migration...")
        catch({
            database.getCollection(USER_PRESENCE_COLLECTION).dropIndexes()
            database.getCollection(NOTIFICATIONS_COLLECTION).dropIndexes()
            database.getCollection(NOTIFICATION_SETTINGS_COLLECTION).dropIndexes()
            database.getCollection(USERS_COLLECTION).dropIndexes()
        }) { logger.warn("Rolling back the user and notification indexes failed.", it) }
    }
}
