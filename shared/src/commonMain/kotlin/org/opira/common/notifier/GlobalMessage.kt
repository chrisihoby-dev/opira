package org.opira.common.notifier

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class GlobalMessage(
    val id: Long = Random.nextLong(),
    val text: String,
    val type: MessageType = MessageType.INFO,
    val isDismissible: Boolean = true
)

@Serializable
enum class MessageType {
    INFO, ERROR, SUCCESS, WARNING
}
