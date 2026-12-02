package org.opira.mobile.navigation

import co.touchlab.kermit.Logger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

data class DeepLinkEvent(
    val route: String?,
    val notificationId: String?,
    val targetId: String?
)

class DeepLinkManager {
    private val logger = Logger.withTag("DeepLinkManager")

    private val _deepLinks = Channel<DeepLinkEvent>(capacity = Channel.BUFFERED)
    val deepLinks: Flow<DeepLinkEvent> = _deepLinks.receiveAsFlow()

    fun emit(event: DeepLinkEvent) {
        logger.i { "Emitting deep link event: route=${event.route}, notificationId=${event.notificationId}" }
        _deepLinks.trySend(event)
    }
}
