package org.opira.scrapapi.scraper.infrastructure.config

import io.github.smiley4.ktoropenapi.OpenApi
import io.github.smiley4.ktoropenapi.config.AuthScheme.BEARER
import io.github.smiley4.ktoropenapi.config.AuthType.HTTP
import io.ktor.server.application.Application
import io.ktor.server.application.install

/**
 * Opira's version, from this module's jar manifest (the root build writes it from gradle.properties), or "development"
 * when the code runs from class folders (`./gradlew run`, tests).
 */
private val apiVersion: String = AppConfig::class.java.`package`?.implementationVersion ?: "development"

fun Application.configureFrameworks(config: AppConfig) {

    install(OpenApi) {
        info {
            title = "Scraper API"
            version = apiVersion
            description = "Scraper endpoints documentation"
        }
        server {
            url = config.appBaseUrl
            description = "Scraper API server"
        }
        security {
            defaultSecuritySchemeNames = setOf("JwtBearer")
            securityScheme("JwtBearer") {
                type = HTTP
                scheme = BEARER
                bearerFormat = "JWT"
                description = "JWT Bearer token"
            }
        }
    }
}

