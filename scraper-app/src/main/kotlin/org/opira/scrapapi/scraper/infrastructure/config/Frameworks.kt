package org.opira.scrapapi.scraper.infrastructure.config

import io.github.smiley4.ktoropenapi.OpenApi
import io.github.smiley4.ktoropenapi.config.AuthScheme.BEARER
import io.github.smiley4.ktoropenapi.config.AuthType.HTTP
import io.ktor.server.application.Application
import io.ktor.server.application.install

fun Application.configureFrameworks(config: AppConfig) {

    install(OpenApi) {
        info {
            title = "Scraper API"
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

