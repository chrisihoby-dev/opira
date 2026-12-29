package org.opira.user.application.ports.outbound.notification

/**
 * Outbound port for recording the lifecycle of a user's real-time connection, so that
 * [UserPresenceChecker] can answer "is this user online anywhere in the cluster".
 *
 * Grouped on purpose: the three operations always travel together (one connection goes online,
 * is kept alive by heartbeats, then goes offline) and have a single consumer, the notification
 * WebSocket endpoint. Splitting them into atomic ports would add no flexibility.
 *
 * Every operation returns `true` when the store acknowledged the change and `false` when it failed;
 * implementations log failures and never throw for storage errors (cancellation still propagates).
 */
interface UserPresenceTracker {

    /** Records that [connectionId] of [userId] is now connected. */
    suspend fun markOnline(userId: String, connectionId: String): Boolean

    /** Refreshes the liveness of [connectionId] of [userId]; presence expires without heartbeats. */
    suspend fun updateHeartbeat(userId: String, connectionId: String): Boolean

    /** Records that [connectionId] of [userId] has disconnected. */
    suspend fun markOffline(userId: String, connectionId: String): Boolean
}
