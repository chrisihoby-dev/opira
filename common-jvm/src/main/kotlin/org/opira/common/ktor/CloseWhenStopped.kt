package org.opira.common.ktor

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped

/**
 * Closes [resource] once the application has stopped. Its coroutines have ended by then: as they are cancelled, they may
 * still need it, to give back a lease or to mark a user as offline.
 *
 * It is for what Ktor's dependency injection does not close: a client that another object holds, and a database, which
 * must stay open longer. What is provided as an `AutoCloseable` is closed by Ktor, before the coroutines are cancelled.
 */
fun Application.closeWhenStopped(resource: AutoCloseable) {
    monitor.subscribe(ApplicationStopped) { resource.close() }
}
