package org.opira.bookapi.infrastructure.config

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

