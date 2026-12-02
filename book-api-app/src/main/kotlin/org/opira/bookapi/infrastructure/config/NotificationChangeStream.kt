package org.opira.bookapi.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import kotlinx.coroutines.launch
import org.opira.bookapi.application.adapters.outbound.notifications.MongoNotificationChangeStreamListener

/**
 * Starts the MongoDB change stream listener that relays notifications inserted by any pod to the
 * WebSocket sessions connected to THIS pod.
 *
 * This is application startup, not routing, so it lives in the composition root. The job is a child
 * of the [Application] scope: Ktor cancels it on shutdown. Must be called after [configureContext]
 * has registered the dependencies.
 */
fun Application.configureNotificationChangeStream() {
    val changeStreamListener: MongoNotificationChangeStreamListener by dependencies

    launch {
        changeStreamListener.startListening()
    }
}
