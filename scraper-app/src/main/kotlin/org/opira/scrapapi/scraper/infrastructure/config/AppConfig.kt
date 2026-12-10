package org.opira.scrapapi.scraper.infrastructure.config

import io.ktor.server.config.ApplicationConfig

data class AppConfig(
    val appBaseUrl: String,
    val supabaseUrl: String,
    val supabaseKey: String,
    val scraperMail: String,
    val scraperPassword: String,
    val postgresUrl: String,
    val postgresUser: String,
    val postgresPassword: String,
    val webApiHost: String,
    val webApiPort: String,
    val googleBookApiUrl: String,
    val googleBookApiKey: String,
    val gutendexApiUrl: String,
    val crossrefApiUrl: String,
    val booksToScrapeUrl: String
) {
    companion object {
        fun load(config: ApplicationConfig): AppConfig {
            return AppConfig(
                appBaseUrl = config.propertyOrNull("api.app-base-url")?.getString().orEmpty(),
                supabaseUrl = config.property("supabase.domain").getString(),
                supabaseKey = config.property("supabase.auth.serviceRole").getString(),
                scraperMail = config.property("supabase.scraper.mail").getString(),
                scraperPassword = config.property("supabase.scraper.password").getString(),
                postgresUrl = config.propertyOrNull("postgres.url")?.getString() ?: "jdbc:postgresql://localhost:5432/collection-process-db",
                postgresUser = config.propertyOrNull("postgres.user")?.getString() ?: "postgres",
                postgresPassword = config.propertyOrNull("postgres.password")?.getString() ?: "postgres",
                webApiHost = config.property("webApi.host").getString(),
                webApiPort = config.property("webApi.port").getString(),
                googleBookApiUrl = config.propertyOrNull("api.google-books")?.getString().orEmpty(),
                googleBookApiKey = config.propertyOrNull("api.google-books-key")?.getString().orEmpty(),
                gutendexApiUrl = config.propertyOrNull("api.gutendex")?.getString().orEmpty(),
                crossrefApiUrl = config.propertyOrNull("api.crossref")?.getString().orEmpty(),
                booksToScrapeUrl = config.propertyOrNull("api.books-to-scrape")?.getString().orEmpty()
            )
        }
    }
}
