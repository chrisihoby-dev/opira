package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.server.application.Application
import io.ktor.server.plugins.di.dependencies
import org.opira.common.infrastructure.observability.configureObservability
import org.opira.common.ktor.closeWhenStopped
import org.opira.common.ktor.configureAuth
import org.opira.common.ktor.configureHTTPConf
import org.opira.scrapapi.scraper.application.ports.outbound.auth.RawTokenRevocationChecker

fun Application.configureContext() {
    val config = AppConfig.load(environment.config)

    configureHTTPConf()
    configureAuth(
        isTokenRevoked = { rawToken -> dependencies.resolve<RawTokenRevocationChecker>().refuses(rawToken) }
    )
    configureScraperContext(config)
    configureObservability()
    configureFrameworks(config)
}

fun Application.configureScraperContext(config: AppConfig) {
    dependencies {
        infrastructureModule(config, this@configureScraperContext::closeWhenStopped)
        sharedCollectionModule()
        apiCollectionModule(config, this@configureScraperContext::closeWhenStopped)
        scrapingCollectionModule(config)
    }
}

/** Whether [rawToken] must be refused as revoked. Only a definite "not revoked" lets it through: when the auth server
 * cannot tell, the token is refused, so an outage never re-opens a logged-out session. */
internal suspend fun RawTokenRevocationChecker.refuses(rawToken: String): Boolean = this(rawToken) != false
