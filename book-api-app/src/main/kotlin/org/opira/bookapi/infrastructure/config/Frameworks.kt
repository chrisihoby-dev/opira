package org.opira.bookapi.infrastructure.config

import io.github.smiley4.ktoropenapi.OpenApi
import io.github.smiley4.ktoropenapi.config.AuthScheme.BEARER
import io.github.smiley4.ktoropenapi.config.AuthType.HTTP
import io.ktor.server.application.Application
import io.ktor.server.application.install

fun Application.configureFrameworks(config: AppConfig) {
    install(OpenApi) {
        info {
            title = "Opira Book API"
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

