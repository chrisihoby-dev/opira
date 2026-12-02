package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import org.opira.common.infrastructure.observability.configureObservability
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf

fun Application.configureContext() {
    val config = AppConfig.load(environment.config)

    configureHTTPConf()
    configureAuth()
    configureScraperContext(config)
    configureObservability()
    configureFrameworks(config)
}

fun Application.configureScraperContext(config: AppConfig) {
    dependencies {
        infrastructureModule(config)
        sharedCollectionModule()
        apiCollectionModule(config)
        scrapingCollectionModule(config)
    }
}


