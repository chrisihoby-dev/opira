package org.opira.bookapi

import io.ktor.server.application.Application
import io.ktor.server.netty.EngineMain
import org.opira.bookapi.application.adapters.inbound.configureCollectProcessApiRouting
import org.opira.bookapi.infrastructure.config.configureContext
import org.opira.bookapi.infrastructure.config.configureNotificationChangeStream
import org.opira.bookapi.infrastructure.config.configureProfileRepair
import org.opira.common.utils.loadDotEnvIfPresent

/**
 * JVM entry point that delegates to Ktor's Netty engine.
 */
fun main(args: Array<String>) {
    loadDotEnvIfPresent()
    EngineMain.main(args)
}

/**
 * Ktor application module.
 *
 * Responsibilities:
 * - Calls [configureContext] to install common HTTP plugins, authentication, DI modules,
 *   OpenAPI and LLM frameworks configured through application.conf.
 * - Registers all API routes via [configureCollectProcessApiRouting].
 * - Starts the notification change stream relay via [configureNotificationChangeStream].
 * - Starts the repair of the stored users via [configureProfileRepair].
 */
fun Application.module() {
    configureContext()
    configureCollectProcessApiRouting()
    configureNotificationChangeStream()
    configureProfileRepair()
}
