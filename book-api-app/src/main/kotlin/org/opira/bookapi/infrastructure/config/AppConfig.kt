package org.opira.bookapi.infrastructure.config

import io.ktor.server.config.ApplicationConfig
import org.opira.book.domain.model.book.model.CoverSource

private const val DEFAULT_FIREBASE_PATH = "service-account.json"
private const val EMPTY_STRING = ""
private const val DEFAULT_ADMIN_USERNAME = "admin"
private const val DEFAULT_GOOGLE_BOOKS_URL = "https://www.googleapis.com/books/v1/volumes"
private const val DEFAULT_OPEN_LIBRARY_URL = "https://openlibrary.org"
private const val DEFAULT_LOOKUP_TIMEOUT_SECONDS = 8L
private const val DEFAULT_FIX_RATE_LIMIT_PER_MINUTE = 10
private const val DEFAULT_FIX_DAILY_CAP = 500
private const val DEFAULT_FIX_CACHE_TTL_MINUTES = 10L
private const val DEFAULT_ACCOUNT_RATE_LIMIT_PER_MINUTE = 20
private const val DEFAULT_STORAGE_BUCKET = "images"
private const val DEFAULT_COVER_FOLDER = "books-cover"
private const val DEFAULT_COVER_COPY_TIMEOUT_SECONDS = 10L

data class AdminBootstrapConfig(
    val email: String = EMPTY_STRING,
    val password: String = EMPTY_STRING,
    val username: String = DEFAULT_ADMIN_USERNAME
)

/** A true/false setting that is off when absent or not exactly `true` or `false`. */
private fun ApplicationConfig.flag(path: String): Boolean =
    propertyOrNull(path)?.getString()?.toBooleanStrictOrNull() ?: false

/**
 * The cover sources named in [text], a comma-separated list of [CoverSource.settingName]s (case and spaces ignored);
 * empty for a blank text. An unknown name stops the start: a misspelt source would otherwise be silently not copied.
 */
fun parseCoverSources(text: String): Set<CoverSource> =
    text.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.mapTo(mutableSetOf()) { name ->
        requireNotNull(CoverSource.entries.firstOrNull { it.settingName == name }) {
            "COVER_COPY_SOURCES: unknown source \"$name\"; known: " +
                CoverSource.entries.joinToString { it.settingName }
        }
    }

/** A text setting, or [default] when it is absent. */
private fun ApplicationConfig.text(path: String, default: String): String =
    propertyOrNull(path)?.getString() ?: default

/** A whole number setting above zero, or [default] when it is absent, not a number, or not above zero. */
private fun ApplicationConfig.positiveLong(path: String, default: Long): Long =
    propertyOrNull(path)?.getString()?.toLongOrNull()?.takeIf { it > 0 } ?: default

/** As [positiveLong], for a setting read as an [Int]. */
private fun ApplicationConfig.positiveInt(path: String, default: Int): Int =
    propertyOrNull(path)?.getString()?.toIntOrNull()?.takeIf { it > 0 } ?: default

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
    /** Sign-ups and account checks one address may ask for in a minute. */
    val accountRateLimitPerMinute: Int = DEFAULT_ACCOUNT_RATE_LIMIT_PER_MINUTE,
    /** Host name of the reverse proxy in front of the API, blank for none (see `configureAccountRequestLimit`). */
    val trustedProxy: String = EMPTY_STRING,
    val databaseEndpoint: String,
    val supabaseDomain: String,
    val supabaseServiceRoleKey: String,
    /** Whether a sign-up counts as confirmed at once, without a mail (see `SupabaseAuthRepository`). */
    val autoConfirmEmail: Boolean = false,
    /** The public Storage bucket covers are stored in, and the folder inside it. */
    val storageBucket: String = DEFAULT_STORAGE_BUCKET,
    val coverFolder: String = DEFAULT_COVER_FOLDER,
    /**
     * The sources whose collected covers are copied into the storage (none by default: the operator switches each one
     * on and answers for its terms), the contact put in the copy requests' `User-Agent`, and the limit for one copy.
     */
    val coverCopySources: Set<CoverSource> = emptySet(),
    val coverCopyContact: String = EMPTY_STRING,
    val coverCopyTimeoutSeconds: Long = DEFAULT_COVER_COPY_TIMEOUT_SECONDS,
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
                accountRateLimitPerMinute =
                    config.positiveInt("accounts.rateLimitPerMinute", DEFAULT_ACCOUNT_RATE_LIMIT_PER_MINUTE),
                trustedProxy = config.text("http.trustedProxy", EMPTY_STRING),
                databaseEndpoint = config.property("database.endpoint").getString(),
                supabaseDomain = config.propertyOrNull("supabase.domain")?.getString() ?: EMPTY_STRING,
                supabaseServiceRoleKey = config.propertyOrNull("supabase.auth.serviceRole")?.getString() ?: EMPTY_STRING,
                autoConfirmEmail = config.flag("supabase.auth.autoConfirmEmail"),
                storageBucket = config.text("supabase.storage.bucket-name", DEFAULT_STORAGE_BUCKET),
                coverFolder = config.text("supabase.storage.books-image-folder", DEFAULT_COVER_FOLDER),
                coverCopySources = parseCoverSources(config.text("cover-copy.sources", EMPTY_STRING)),
                coverCopyContact = config.text("cover-copy.contact", EMPTY_STRING),
                coverCopyTimeoutSeconds = config.positiveLong("cover-copy.timeoutSeconds", DEFAULT_COVER_COPY_TIMEOUT_SECONDS),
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
