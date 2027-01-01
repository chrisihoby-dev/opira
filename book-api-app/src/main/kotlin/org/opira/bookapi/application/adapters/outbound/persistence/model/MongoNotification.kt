package org.opira.bookapi.application.adapters.outbound.persistence.model

import kotlin.time.Clock
import kotlin.time.Instant
import org.bson.codecs.pojo.annotations.BsonId
import org.bson.types.ObjectId
import org.opira.common.notifications.Notification
import org.opira.user.domain.core.NotificationType
import org.opira.user.domain.core.UserNotification

/**
 * @property storedBy The instance that stored it, which also shows it on its own connections. The others relay it to theirs.
 * It is `null` on a notification stored before this field existed.
 */
data class MongoNotification(
    @BsonId val id: ObjectId = ObjectId.get(),
    val notificationId: String,
    val userId: String,
    val text: String,
    val type: String = "INFO",
    val isRead: Boolean = false,
    val timestamp: Instant = Clock.System.now(),
    val route: String? = null,
    val targetId: String? = null,
    val storedBy: String? = null
)

/**
 * Maps the stored document to the domain notification. [NotificationType.valueOf] is deliberate:
 * an unknown stored type fails loudly (the repository logs it) instead of silently becoming INFO.
 */
fun MongoNotification.toDomain() = UserNotification(
    id = notificationId,
    userId = userId,
    text = text,
    type = NotificationType.valueOf(type),
    timestamp = timestamp,
    isRead = isRead,
    route = route,
    targetId = targetId
)

fun Notification.toMongo(userId: String) = MongoNotification(
    notificationId = id,
    userId = userId,
    text = text,
    type = type.name,
    isRead = isRead,
    timestamp = timestamp,
    route = route,
    targetId = targetId
)
