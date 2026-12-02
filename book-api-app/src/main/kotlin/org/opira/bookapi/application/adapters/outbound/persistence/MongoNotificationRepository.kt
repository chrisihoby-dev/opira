package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Sorts.descending
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.outbound.persistence.model.toDomain
import org.opira.bookapi.application.adapters.outbound.persistence.model.toMongo
import org.opira.common.notifications.Notification
import org.opira.user.application.ports.outbound.notification.SaveNotificationPort
import org.opira.user.domain.core.UserNotification
import org.slf4j.LoggerFactory

class MongoNotificationRepository(database: MongoDatabase) : SaveNotificationPort {
    private val collection = database.getCollection<MongoNotification>("notifications")
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun invoke(notification: UserNotification): Boolean {
        return runCatching {
            val mongo = MongoNotification(
                notificationId = notification.id,
                userId = notification.userId,
                text = notification.text,
                type = notification.type.name,
                isRead = notification.isRead,
                timestamp = notification.timestamp,
                route = notification.route,
                targetId = notification.targetId
            )
            collection.insertOne(mongo)
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to save notification ${notification.id} for user ${notification.userId}", e)
            false
        }
    }

    suspend fun saveNotification(userId: String, notification: Notification): Boolean {
        return runCatching {
            val mongo = notification.toMongo(userId)
            collection.insertOne(mongo)
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to save notification for user $userId", e)
            false
        }
    }

    suspend fun getNotifications(userId: String, page: Int = 0, pageSize: Int = 10): List<UserNotification> {
        return runCatching {
            collection.find(eq("userId", userId))
                .sort(descending("timestamp"))
                .skip(page * pageSize)
                .limit(pageSize)
                .toList()
                .map { it.toDomain() }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to retrieve notifications for user $userId", e)
            emptyList()
        }
    }

    suspend fun markAsRead(userId: String, notificationId: String): Boolean {
        return runCatching {
            val result = collection.updateOne(
                filter = and(eq("userId", userId), eq("notificationId", notificationId)),
                update = Updates.set("isRead", true)
            )
            result.modifiedCount > 0
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to mark notification $notificationId as read for user $userId", e)
            false
        }
    }

    suspend fun markAllAsRead(userId: String): Boolean {
        return runCatching {
            collection.updateMany(
                filter = eq("userId", userId),
                update = Updates.set("isRead", true)
            )
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to mark all notifications as read for user $userId", e)
            false
        }
    }
}
