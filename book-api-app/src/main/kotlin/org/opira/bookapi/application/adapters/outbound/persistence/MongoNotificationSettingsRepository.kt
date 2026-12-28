package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.ne
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.firstOrNull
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

    suspend fun saveSettings(settings: UserNotificationSettings): NotificationSettingsResponse {
        return catch({
            // Try to find existing settings to preserve data
            val existing = collection.find(eq("userId", settings.userId)).firstOrNull()

            val toSave = if (existing != null) {
                existing.copy(
                    fcmToken = if (settings.clearToken) null else (settings.fcmToken ?: existing.fcmToken),
                    isPushEnabled = settings.isPushEnabled, // We always update the toggle
                    platform = settings.platform,
                    lastUpdated = Clock.System.now()
                )
            } else {
                val domainSettings = if (settings.clearToken) settings.copy(fcmToken = null) else settings
                domainSettings.toMongo()
            }

            collection.replaceOne(
                filter = eq("userId", settings.userId),
                replacement = toSave,
                options = ReplaceOptions().upsert(true)
            )
            NotificationSettingsSuccess(toSave.toDomain())
        }) { e ->
            logger.error("Failed to save notification settings for user ${settings.userId}", e)
            NotificationSettingsError(
                message = "Database error occurred while saving settings.",
                source = NotificationErrorSource.DATABASE
            )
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

private fun UserNotificationSettings.toMongo() = MongoUserNotificationSettings(
    userId = userId,
    fcmToken = fcmToken,
    isPushEnabled = isPushEnabled,
    platform = platform,
    lastUpdated = lastUpdated?.let { Instant.fromEpochMilliseconds(it) } ?: Clock.System.now()
)

private fun MongoUserNotificationSettings.toDomain() = UserNotificationSettings(
    userId = userId,
    fcmToken = fcmToken,
    isPushEnabled = isPushEnabled,
    platform = platform,
    lastUpdated = lastUpdated.toEpochMilliseconds()
)
