package org.opira.bookapi.application.adapters.outbound.notifications

import arrow.core.raise.catch
import com.mongodb.MongoCommandException
import com.mongodb.client.model.Aggregates.match
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.ne
import com.mongodb.client.model.changestream.OperationType
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.outbound.persistence.model.toDomain
import org.opira.user.application.ports.outbound.notification.RealtimeNotificationSender
import org.slf4j.LoggerFactory

/** MongoDB's answer when it is not a replica set: it has no change streams, and asking again would not help. */
private const val CHANGE_STREAMS_UNSUPPORTED = 40573

private val RESTART_DELAY = 5.seconds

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

    /**
     * Listens until it is cancelled. A MongoDB that restarts ends the stream, so it is opened again, from that moment on:
     * starting where it stopped would meet again a notification that cannot be read. What was missed is in the history.
     */
    suspend fun startListening() {
        logger.info("Listening to the notifications that other instances store")
        while (true) {
            val failure = catch<Throwable?>({
                relayUntilTheStreamEnds()
                null
            }) { it }
            if (failure is MongoCommandException && failure.errorCode == CHANGE_STREAMS_UNSUPPORTED) {
                logger.warn("MongoDB is not a replica set: notifications stored by another instance are not shown live here.")
                return
            }
            logger.warn("The stream of notifications ended: {}. Opening it again in {}.", failure?.message ?: "closed by MongoDB", RESTART_DELAY)
            delay(RESTART_DELAY)
        }
    }

    private suspend fun relayUntilTheStreamEnds() =
        collection.watch<MongoNotification>(storedByOthers).collect { change -> change.fullDocument?.let { relay(it) } }

    private suspend fun relay(stored: MongoNotification) = catch({
        if (sendRealtime(stored.toDomain())) {
            logger.debug("Showed notification {} of another instance to user {}", stored.notificationId, stored.userId)
        }
    }) { e ->
        logger.warn("Notification {} cannot be shown live", stored.notificationId, e)
    }
}
