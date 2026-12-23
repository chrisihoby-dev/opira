package org.opira.bookapi.infrastructure.config

import io.github.smiley4.ktoropenapi.OpenApi
import io.github.smiley4.ktoropenapi.config.AuthScheme.BEARER
import io.github.smiley4.ktoropenapi.config.AuthType.HTTP
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.ratelimit.RateLimitRouteSelector

/**
 * Opira's version, from this module's jar manifest (the root build writes it from gradle.properties), or "development"
 * when the code runs from class folders (`./gradlew run`, tests).
 */
private val apiVersion: String = AppConfig::class.java.`package`?.implementationVersion ?: "development"

fun Application.configureFrameworks(config: AppConfig) {
    install(OpenApi) {
        // Otherwise the name of the limit becomes part of the documented path.
        ignoredRouteSelectors = setOf(RateLimitRouteSelector::class)
        info {
            title = "Opira Book API"
            version = apiVersion
            description = "Books, search, users and the book fixer of the Opira platform"
        }
        server {
            url = config.appBaseUrl
            description = "Opira Book API server"
        }
        security {
            defaultSecuritySchemeNames = setOf("JwtBearer")
            securityScheme("JwtBearer") {
                type = HTTP
                scheme = BEARER
            }
        }
    }
}

