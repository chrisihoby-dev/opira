package org.opira.common.notifications

import kotlin.time.Clock.System.now
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import org.opira.common.notifier.MessageType

@Serializable
data class Notification(
    val id: String,
    val text: String,
    val type: MessageType = MessageType.INFO,
    val timestamp: Instant = now(),
    val isRead: Boolean = false,
    val route: String? = null,
    val targetId: String? = null
)
