package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.MongoException
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.ne
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Clock
import kotlinx.coroutines.flow.firstOrNull
import org.bson.conversions.Bson
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserNotificationSettings
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsResponse
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.UserNotificationSettings
import org.slf4j.LoggerFactory

/**
 * Persistence adapter for user notification settings using MongoDB.
 */
class MongoNotificationSettingsRepository(database: MongoDatabase) {
    private val collection = database.getCollection<MongoUserNotificationSettings>("notification_settings")
    private val logger = LoggerFactory.getLogger(javaClass)

    /**
     * Writes only what [settings] say, in one step: a change of the toggle alone never writes the token, so it cannot take
     * back a device that someone else has registered in the meantime.
     *
     * The unique index on the token refuses one that another user has. Two first saves of one user at the same moment can
     * meet the one on the user in the same way, and the answer is the same: do it again.
     */
    suspend fun saveSettings(settings: UserNotificationSettings): NotificationSettingsResponse {
        return catch({
            val stored = collection.findOneAndUpdate(
                filter = eq("userId", settings.userId),
                update = settings.toUpdate(),
                options = FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)
            )
            NotificationSettingsSuccess(checkNotNull(stored) { "Saving the settings returned no document" }.toDomain())
        }) { e ->
            if (e is MongoException && e.isDuplicateKey()) {
                logger.info("The settings of user ${settings.userId} met another save at the same moment")
                NotificationSettingsError(
                    message = "This device was registered by someone else at the same moment. Try again.",
                    source = NotificationErrorSource.CONFLICT
                )
            } else {
                logger.error("Failed to save notification settings for user ${settings.userId}", e)
                NotificationSettingsError(
                    message = "Database error occurred while saving settings.",
                    source = NotificationErrorSource.DATABASE
                )
            }
        }
    }

    /** Sets the token to null in the settings of every user who has it, except [keptBy]. The token is never logged. */
    suspend fun releasePushToken(token: String, keptBy: String): Boolean {
        return catch({
            collection.updateMany(
                filter = and(eq("fcmToken", token), ne("userId", keptBy)),
                update = Updates.set("fcmToken", null)
            )
            true
        }) { e ->
            logger.error("Failed to take the push token of user $keptBy away from the other users", e)
            false
        }
    }

    suspend fun getSettings(userId: String): UserNotificationSettings? {
        return catch({
            collection.find(eq("userId", userId)).firstOrNull()?.toDomain()
        }) { e ->
            logger.error("Failed to fetch notification settings for user $userId", e)
            null
        }
    }
}

private fun UserNotificationSettings.toUpdate(): Bson {
    val token = when {
        clearToken -> Updates.set("fcmToken", null)
        fcmToken != null -> Updates.set("fcmToken", fcmToken)
        else -> null
    }
    return Updates.combine(
        listOfNotNull(
            Updates.set("isPushEnabled", isPushEnabled),
            Updates.set("platform", platform),
            Updates.set("lastUpdated", Clock.System.now()),
            token
        )
    )
}

private fun MongoUserNotificationSettings.toDomain() = UserNotificationSettings(
    userId = userId,
    fcmToken = fcmToken,
    isPushEnabled = isPushEnabled,
    platform = platform,
    lastUpdated = lastUpdated.toEpochMilliseconds()
)
