package org.opira.bookapi.application.adapters.outbound.notifications

import arrow.core.raise.catch
import com.mongodb.client.model.Aggregates.match
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.ne
import com.mongodb.client.model.changestream.OperationType
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.outbound.persistence.model.toDomain
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.slf4j.LoggerFactory

/**
 * Shows, on the connections this instance holds, the notifications that the **other** instances store. MongoDB tells it
 * about them. Those of this instance ([instanceId]) are left out: they were already sent when they were stored.
 */
class MongoNotificationChangeStreamListener(
    database: MongoDatabase,
    instanceId: String,
    private val sendRealtime: RealtimeNotificationSender
) {
    private val collection = database.getCollection<MongoNotification>("notifications")
    private val logger = LoggerFactory.getLogger(javaClass)

    private val storedByOthers = listOf(
        match(and(eq("operationType", OperationType.INSERT.value), ne("fullDocument.${MongoNotification::storedBy.name}", instanceId)))
    )

    suspend fun startListening() {
        logger.info("Listening to the notifications that other instances store")
        catch({
            collection.watch<MongoNotification>(storedByOthers).collect { change -> change.fullDocument?.let { relay(it) } }
        }) { e ->
            logger.warn("MongoDB Change Stream watch failed or not supported in this environment: {}", e.message)
        }
    }

    private suspend fun relay(stored: MongoNotification) {
        if (sendRealtime(stored.toDomain())) {
            logger.debug("Showed notification {} of another instance to user {}", stored.notificationId, stored.userId)
        }
    }
}
