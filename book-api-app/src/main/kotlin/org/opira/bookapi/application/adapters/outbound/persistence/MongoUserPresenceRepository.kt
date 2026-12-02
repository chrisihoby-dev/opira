package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.gte
import com.mongodb.client.model.Updates.set
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserPresence
import org.opira.user.application.ports.outbound.notification.UserPresencePort
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker
import org.slf4j.LoggerFactory

private const val PRESENCE_EXPIRATION_SECONDS = 120L

class MongoUserPresenceRepository(database: MongoDatabase) : UserPresencePort, UserPresenceTracker {
    private val collection = database.getCollection<MongoUserPresence>("user_presence")
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun markOnline(userId: String, connectionId: String): Boolean {
        return runCatching {
            val presence = MongoUserPresence(
                userId = userId,
                connectionId = connectionId
            )
            collection.insertOne(presence)
            logger.debug("Marked user {} online with connectionId {}", userId, connectionId)
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to mark user $userId online with connectionId $connectionId", e)
            false
        }
    }

    override suspend fun updateHeartbeat(userId: String, connectionId: String): Boolean {
        return runCatching {
            val filter = and(eq("userId", userId), eq("connectionId", connectionId))
            val update = set(MongoUserPresence::lastHeartbeat.name, now())
            val result = collection.updateOne(filter, update)
            if (result.matchedCount > 0) {
                logger.debug("Updated heartbeat for user {} (connectionId: {})", userId, connectionId)
            }
            result.wasAcknowledged()
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to update heartbeat for user $userId with connectionId $connectionId", e)
            false
        }
    }

    override suspend fun markOffline(userId: String, connectionId: String): Boolean {
        return runCatching {
            val filter = and(eq("userId", userId), eq("connectionId", connectionId))
            collection.deleteMany(filter)
            logger.debug("Marked user {} offline for connectionId {}", userId, connectionId)
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to mark user $userId offline for connectionId $connectionId", e)
            false
        }
    }

    override suspend fun invoke(userId: String): Boolean {
        return runCatching {
            val minHeartbeat = now().minus(PRESENCE_EXPIRATION_SECONDS.seconds)
            val filter = and(
                eq("userId", userId),
                gte(MongoUserPresence::lastHeartbeat.name, minHeartbeat)
            )
            collection.find(filter).firstOrNull() != null
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            logger.error("Failed to query presence for user $userId", e)
            false
        }
    }
}
