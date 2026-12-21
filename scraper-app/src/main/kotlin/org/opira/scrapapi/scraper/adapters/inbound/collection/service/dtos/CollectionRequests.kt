package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import kotlinx.serialization.Serializable
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.DEFAULT_CONCURRENCY
import org.opira.book.application.ports.inbound.collection.DEFAULT_DELAY_MS
import org.opira.book.domain.model.book.scraped.DataSource

const val GOOGLE_BOOKS_MIN_CONCURRENCY = 1
const val GOOGLE_BOOKS_DEFAULT_CONCURRENCY = 1
const val GOOGLE_BOOKS_MAX_CONCURRENCY = 2
const val GOOGLE_BOOKS_DEFAULT_DELAY_MS = 1000L
const val GOOGLE_BOOKS_MIN_DELAY_MS = 1000L

/**
 * Crossref's public pool takes one query at a time and one per second. The engine shortens a delay by up to 15 % (its
 * jitter), so 1.2 s keeps every gap above that second.
 */
const val CROSSREF_CONCURRENCY = 1
const val CROSSREF_MIN_DELAY_MS = 1200L

/**
 * Pace limits for the sources without limits of their own. Below one request at a time a scrape batch cannot run (its
 * semaphore needs a permit), so the session would pause on its first batch. Books to Scrape is built for scraping
 * practice, so it gets what the web form offers; Gutendex is a free service run by volunteers, and an API session asks
 * for `concurrency` pages before any page can say it is the last, so it gets fewer.
 */
const val COLLECTION_MIN_CONCURRENCY = 1
const val BOOKS_TO_SCRAPE_MAX_CONCURRENCY = 10
const val GUTENBERG_MAX_CONCURRENCY = 3
const val COLLECTION_MIN_DELAY_MS = 0L

@Serializable
enum class CollectionTypeDto {
    SCRAPE, API
}

@Serializable
enum class DataSourceDto {
    BOOKS_TO_SCRAPE, GUTENBERG, GOOGLE_BOOKS, CROSSREF;

    fun toDomain(): DataSource = when (this) {
        BOOKS_TO_SCRAPE -> DataSource.BOOKS_TO_SCRAPE
        GUTENBERG -> DataSource.GUTENBERG
        GOOGLE_BOOKS -> DataSource.GOOGLE_BOOKS
        CROSSREF -> DataSource.CROSSREF
    }
}

/**
 * The API's value for a domain source. One branch per source and no `else`, so a new [DataSource] stops the compile
 * here until the API has a value for it, and that value then stops it at [DataSourceDto.toDomain] and at the request.
 */
fun DataSource.toDto(): DataSourceDto = when (this) {
    DataSource.BOOKS_TO_SCRAPE -> DataSourceDto.BOOKS_TO_SCRAPE
    DataSource.GUTENBERG -> DataSourceDto.GUTENBERG
    DataSource.GOOGLE_BOOKS -> DataSourceDto.GOOGLE_BOOKS
    DataSource.CROSSREF -> DataSourceDto.CROSSREF
}

@Serializable
data class BooksCollectionRequest(
    val type: CollectionTypeDto,
    val dataSource: DataSourceDto,
    val searchText: String? = null,
    val label: String? = null,
    val query: String? = null,
    val concurrency: Int? = null,
    val delayMs: Long? = null,
    val apiKey: String? = null
) {
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (dataSource == DataSourceDto.GOOGLE_BOOKS) {
            if (query.isNullOrBlank()) {
                errors.add("Google Books query cannot be blank")
            }
            if (apiKey != null && apiKey.isBlank()) {
                errors.add("Google Books apiKey cannot be blank when provided")
            }
        }
        if (dataSource == DataSourceDto.GUTENBERG && (query ?: searchText).isNullOrBlank()) {
            // A blank Gutendex search would walk the whole Gutenberg catalogue (about 70,000 books).
            errors.add("Gutenberg query cannot be blank")
        }
        if (dataSource == DataSourceDto.CROSSREF && (query ?: searchText).isNullOrBlank()) {
            errors.add("Crossref query cannot be blank")
        }
        return errors
    }

    fun toTarget(initiatedBy: String): CollectionTarget {
        val delay = (delayMs ?: DEFAULT_DELAY_MS).withinPace()
        return when (dataSource) {
            DataSourceDto.GOOGLE_BOOKS -> toGoogleBooksTarget(initiatedBy, resolveGoogleBooksConcurrency(), resolveGoogleBooksDelay())
            DataSourceDto.BOOKS_TO_SCRAPE ->
                toBooksToScrapeTarget(initiatedBy, (concurrency ?: DEFAULT_CONCURRENCY).withinPace(BOOKS_TO_SCRAPE_MAX_CONCURRENCY), delay)
            DataSourceDto.GUTENBERG ->
                toGutenbergTarget(initiatedBy, (concurrency ?: DEFAULT_CONCURRENCY).withinPace(GUTENBERG_MAX_CONCURRENCY), delay)
            DataSourceDto.CROSSREF -> toCrossrefTarget(initiatedBy, crossrefDelay(delayMs))
        }
    }

    private fun resolveGoogleBooksConcurrency(): Int =
        (concurrency ?: GOOGLE_BOOKS_DEFAULT_CONCURRENCY).coerceIn(GOOGLE_BOOKS_MIN_CONCURRENCY, GOOGLE_BOOKS_MAX_CONCURRENCY)

    private fun resolveGoogleBooksDelay(): Long =
        if (delayMs == null || delayMs <= 0L) GOOGLE_BOOKS_DEFAULT_DELAY_MS else delayMs.coerceAtLeast(GOOGLE_BOOKS_MIN_DELAY_MS)

    private fun toGoogleBooksTarget(initiatedBy: String, conc: Int, delay: Long) =
        CollectionTarget.ApiCollection.LabelValueIndexedQuery(
            dataSource = DataSource.GOOGLE_BOOKS,
            initiatedBy = initiatedBy,
            searchLabel = label ?: "subject",
            searchValue = query.orEmpty(),
            concurrency = conc,
            delayMs = delay
        )

    /** Project Gutenberg through Gutendex: a free-text search over titles and authors. */
    private fun toGutenbergTarget(initiatedBy: String, conc: Int, delay: Long) =
        CollectionTarget.ApiCollection.SimpleIndexedQuery(
            dataSource = DataSource.GUTENBERG,
            initiatedBy = initiatedBy,
            query = (query ?: searchText).orEmpty().trim(),
            concurrency = conc,
            delayMs = delay
        )

    /** Books registered with Crossref: a free-text search, at the pace its public pool allows. */
    private fun toCrossrefTarget(initiatedBy: String, delay: Long) =
        CollectionTarget.ApiCollection.SimpleIndexedQuery(
            dataSource = DataSource.CROSSREF,
            initiatedBy = initiatedBy,
            query = (query ?: searchText).orEmpty().trim(),
            concurrency = CROSSREF_CONCURRENCY,
            delayMs = delay
        )

    /** The site has no search: [searchText] (or [query]) names a category; blank means the whole catalogue. */
    private fun toBooksToScrapeTarget(initiatedBy: String, conc: Int, delay: Long) =
        CollectionTarget.WebScrape.SearchSession(
            initiatedBy = initiatedBy,
            dataSource = DataSource.BOOKS_TO_SCRAPE,
            searchQuery = searchText ?: query.orEmpty(),
            concurrency = conc,
            delayMs = delay
        )
}

@Serializable
data class UrlsToCollectRequest(
    val urls: List<String>,
)

@Serializable
data class ResumeSessionRequest(
    val concurrency: Int? = null,
    val delayMs: Long? = null
) {
    fun forGoogleBooks(): ResumeSessionRequest = ResumeSessionRequest(
        concurrency = concurrency?.coerceIn(GOOGLE_BOOKS_MIN_CONCURRENCY, GOOGLE_BOOKS_MAX_CONCURRENCY),
        delayMs = delayMs?.let { if (it <= 0L) GOOGLE_BOOKS_DEFAULT_DELAY_MS else it.coerceAtLeast(GOOGLE_BOOKS_MIN_DELAY_MS) }
    )

    /** A resumed Crossref session keeps the pace of its public pool, whatever the request asks (no delay: the stored one). */
    fun forCrossref(): ResumeSessionRequest =
        ResumeSessionRequest(concurrency = CROSSREF_CONCURRENCY, delayMs = delayMs?.let(::crossrefDelay))

    /** A resumed Books to Scrape session stays within its pace limits; what the request does not name keeps the stored value. */
    fun forBooksToScrape(): ResumeSessionRequest = withinPace(BOOKS_TO_SCRAPE_MAX_CONCURRENCY)

    /** A resumed Gutenberg session stays within its pace limits; what the request does not name keeps the stored value. */
    fun forGutenberg(): ResumeSessionRequest = withinPace(GUTENBERG_MAX_CONCURRENCY)

    private fun withinPace(maxConcurrency: Int) =
        ResumeSessionRequest(concurrency = concurrency?.withinPace(maxConcurrency), delayMs = delayMs?.withinPace())
}

private fun Int.withinPace(maxConcurrency: Int): Int = coerceIn(COLLECTION_MIN_CONCURRENCY, maxConcurrency)

private fun Long.withinPace(): Long = coerceAtLeast(COLLECTION_MIN_DELAY_MS)

/** The requested delay, raised to Crossref's minimum. */
private fun crossrefDelay(requested: Long?): Long = (requested ?: CROSSREF_MIN_DELAY_MS).coerceAtLeast(CROSSREF_MIN_DELAY_MS)
