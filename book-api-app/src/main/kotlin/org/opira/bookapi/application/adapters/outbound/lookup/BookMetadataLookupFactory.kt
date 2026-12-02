package org.opira.bookapi.application.adapters.outbound.lookup

import kotlin.time.Duration
import org.opira.book.application.ports.outbound.errorFixer.BookMetadataLookup
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.LookupResult
import org.slf4j.LoggerFactory

private const val GOOGLE_BOOKS = "Google Books"

/**
 * Hosts, key and time limit of the catalog lookups. The hosts are fixed configuration: no part of a book record ever
 * picks where a request goes.
 *
 * @property timeout Hard limit for each source; a source that exceeds it is skipped with a warning.
 */
data class LookupSettings(
    val googleBooksUrl: String,
    val googleBooksApiKey: String,
    val openLibraryUrl: String,
    val timeout: Duration,
)

/**
 * Builds the application-wide lookup: our own catalog by exact ISBN, Open Library by source id, and Google Books.
 * It owns one HTTP client, so the returned object is [AutoCloseable] and must be closed on shutdown.
 */
fun buildBookMetadataLookup(
    settings: LookupSettings,
    findBookByIsbn: suspend (String) -> BookItem?,
): BookMetadataLookup {
    val client = newLookupHttpClient()
    val google: BookMetadataLookup = if (settings.googleBooksApiKey.isBlank()) {
        LoggerFactory.getLogger(CompositeBookMetadataLookup::class.java)
            .warn("GOOGLE_BOOKS_API_KEY is not set: Google Books is not used to fix books (anonymous calls get HTTP 429).")
        BookMetadataLookup { LookupResult(warnings = listOf("Google Books is not configured on this server.")) }
    } else {
        GoogleBooksLookup(client, settings.googleBooksUrl, settings.googleBooksApiKey)
    }
    return CompositeBookMetadataLookup(
        sources = listOf(
            "Opira catalog" to CatalogIsbnLookup(findBookByIsbn),
            "Open Library" to OpenLibraryLookup(client, settings.openLibraryUrl),
            GOOGLE_BOOKS to google,
        ),
        timeout = settings.timeout,
        ownedClient = client,
    )
}
