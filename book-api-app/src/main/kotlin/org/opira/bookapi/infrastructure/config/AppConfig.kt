package org.opira.bookapi.infrastructure.config

import io.ktor.server.config.ApplicationConfig

private const val DEFAULT_FIREBASE_PATH = "service-account.json"
private const val EMPTY_STRING = ""
private const val DEFAULT_ADMIN_USERNAME = "admin"
private const val DEFAULT_GOOGLE_BOOKS_URL = "https://www.googleapis.com/books/v1/volumes"
private const val DEFAULT_OPEN_LIBRARY_URL = "https://openlibrary.org"
private const val DEFAULT_LOOKUP_TIMEOUT_SECONDS = 8L
private const val DEFAULT_FIX_RATE_LIMIT_PER_MINUTE = 10
private const val DEFAULT_FIX_DAILY_CAP = 500
private const val DEFAULT_FIX_CACHE_TTL_MINUTES = 10L
private const val DEFAULT_STORAGE_BUCKET = "images"
private const val DEFAULT_COVER_FOLDER = "books-cover"

data class AdminBootstrapConfig(
    val email: String = EMPTY_STRING,
    val password: String = EMPTY_STRING,
    val username: String = DEFAULT_ADMIN_USERNAME
)

/** A true/false setting that is off when absent or not exactly `true` or `false`. */
private fun ApplicationConfig.flag(path: String): Boolean =
    propertyOrNull(path)?.getString()?.toBooleanStrictOrNull() ?: false

/** A text setting, or [default] when it is absent. */
private fun ApplicationConfig.text(path: String, default: String): String =
    propertyOrNull(path)?.getString() ?: default

data class AppConfig(
    val openRouterApiKey: String,
    val openRouterModel: String,
    val openRouterTimeoutSeconds: Long,
    val googleBooksUrl: String,
    val googleBooksApiKey: String,
    val openLibraryUrl: String,
    val lookupTimeoutSeconds: Long,
    val fixRateLimitPerMinute: Int,
    val fixDailyCap: Int,
    val fixCacheTtlMinutes: Long,
    val databaseEndpoint: String,
    val supabaseDomain: String,
    val supabaseServiceRoleKey: String,
    /** The public Storage bucket covers are stored in, and the folder inside it. */
    val storageBucket: String = DEFAULT_STORAGE_BUCKET,
    val coverFolder: String = DEFAULT_COVER_FOLDER,
    val firebaseServiceAccountPath: String,
    val appBaseUrl: String,
    val adminBootstrap: AdminBootstrapConfig = AdminBootstrapConfig(),
    val seedCatalogEnabled: Boolean = false
) {
    companion object {
        fun load(config: ApplicationConfig): AppConfig {
            return AppConfig(
                openRouterApiKey = config.property("ai.openRouter.apiKey").getString(),
                openRouterModel = config.property("ai.openRouter.model").getString(),
                openRouterTimeoutSeconds = config.property("ai.openRouter.timeoutSeconds").getString().toLong(),
                googleBooksUrl = config.propertyOrNull("api.google-books")?.getString() ?: DEFAULT_GOOGLE_BOOKS_URL,
                googleBooksApiKey = config.propertyOrNull("api.google-books-key")?.getString() ?: EMPTY_STRING,
                openLibraryUrl = config.propertyOrNull("api.open-library")?.getString() ?: DEFAULT_OPEN_LIBRARY_URL,
                lookupTimeoutSeconds = config.propertyOrNull("lookup.timeoutSeconds")?.getString()?.toLongOrNull()
                    ?: DEFAULT_LOOKUP_TIMEOUT_SECONDS,
                fixRateLimitPerMinute = config.propertyOrNull("fix.rateLimitPerMinute")?.getString()?.toIntOrNull()
                    ?: DEFAULT_FIX_RATE_LIMIT_PER_MINUTE,
                fixDailyCap = config.propertyOrNull("fix.dailyCap")?.getString()?.toIntOrNull() ?: DEFAULT_FIX_DAILY_CAP,
                fixCacheTtlMinutes = config.propertyOrNull("fix.cacheTtlMinutes")?.getString()?.toLongOrNull()
                    ?: DEFAULT_FIX_CACHE_TTL_MINUTES,
                databaseEndpoint = config.property("database.endpoint").getString(),
                supabaseDomain = config.propertyOrNull("supabase.domain")?.getString() ?: EMPTY_STRING,
                supabaseServiceRoleKey = config.propertyOrNull("supabase.auth.serviceRole")?.getString() ?: EMPTY_STRING,
                storageBucket = config.text("supabase.storage.bucket-name", DEFAULT_STORAGE_BUCKET),
                coverFolder = config.text("supabase.storage.books-image-folder", DEFAULT_COVER_FOLDER),
                firebaseServiceAccountPath = config.propertyOrNull("firebase.service-account-path")?.getString() ?: DEFAULT_FIREBASE_PATH,
                appBaseUrl = config.property("api.app-base-url").getString(),
                adminBootstrap = AdminBootstrapConfig(
                    email = config.propertyOrNull("admin.bootstrap.email")?.getString() ?: EMPTY_STRING,
                    password = config.propertyOrNull("admin.bootstrap.password")?.getString() ?: EMPTY_STRING,
                    username = config.propertyOrNull("admin.bootstrap.username")?.getString() ?: DEFAULT_ADMIN_USERNAME
                ),
                seedCatalogEnabled = config.flag("seed.catalog.enabled")
            )
        }
    }
}
