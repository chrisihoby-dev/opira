package org.opira.bookapi.infrastructure.config

import io.github.smiley4.ktoropenapi.OpenApi
import io.github.smiley4.ktoropenapi.config.AuthScheme.BEARER
import io.github.smiley4.ktoropenapi.config.AuthType.HTTP
import io.ktor.server.application.Application
import io.ktor.server.application.install

fun Application.configureFrameworks(config: AppConfig) {
    install(OpenApi) {
        info {
            title = "Asphalte API"
            description = "Asphalte endpoints documentation"
        }
        server {
            url = config.appBaseUrl
            description = "Asphalte API server"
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

