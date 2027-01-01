package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.gte
import com.mongodb.client.model.Updates.set
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.firstOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoUserPresence
import org.opira.user.application.ports.outbound.notification.UserPresenceChecker
import org.opira.user.application.ports.outbound.notification.UserPresenceTracker
import org.slf4j.LoggerFactory

/**
 * How long a connection counts without a sign of life, for an instance that was killed and could not say that its
 * connections were gone. The WebSocket route gives a sign every 10 seconds, so a live connection can miss a few.
 */
private const val PRESENCE_EXPIRATION_SECONDS = 45L

class MongoUserPresenceRepository(database: MongoDatabase) : UserPresenceChecker, UserPresenceTracker {
    private val collection = database.getCollection<MongoUserPresence>("user_presence")
    private val logger = LoggerFactory.getLogger(javaClass)

    override suspend fun markOnline(userId: String, connectionId: String): Boolean {
        return catch({
            val presence = MongoUserPresence(
                userId = userId,
                connectionId = connectionId
            )
            collection.insertOne(presence)
            logger.debug("Marked user {} online with connectionId {}", userId, connectionId)
            true
        }) { e ->
            logger.error("Failed to mark user $userId online with connectionId $connectionId", e)
            false
        }
    }

    override suspend fun updateHeartbeat(userId: String, connectionId: String): Boolean {
        return catch({
            val filter = and(eq("userId", userId), eq("connectionId", connectionId))
            val update = set(MongoUserPresence::lastHeartbeat.name, now())
            val result = collection.updateOne(filter, update)
            if (result.matchedCount > 0) {
                logger.debug("Updated heartbeat for user {} (connectionId: {})", userId, connectionId)
            }
            result.wasAcknowledged()
        }) { e ->
            logger.error("Failed to update heartbeat for user $userId with connectionId $connectionId", e)
            false
        }
    }

    override suspend fun markOffline(userId: String, connectionId: String): Boolean {
        return catch({
            val filter = and(eq("userId", userId), eq("connectionId", connectionId))
            collection.deleteMany(filter)
            logger.debug("Marked user {} offline for connectionId {}", userId, connectionId)
            true
        }) { e ->
            logger.error("Failed to mark user $userId offline for connectionId $connectionId", e)
            false
        }
    }

    override suspend fun invoke(userId: String): Boolean {
        return catch({
            val minHeartbeat = now().minus(PRESENCE_EXPIRATION_SECONDS.seconds)
            val filter = and(
                eq("userId", userId),
                gte(MongoUserPresence::lastHeartbeat.name, minHeartbeat)
            )
            collection.find(filter).firstOrNull() != null
        }) { e ->
            logger.error("Failed to query presence for user $userId", e)
            false
        }
    }
}
