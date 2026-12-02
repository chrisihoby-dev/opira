package org.opira.bookapi.infrastructure.seed

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.common.utils.scrapedBookId

private const val GUTENBERG_EBOOK_URL = "https://www.gutenberg.org/ebooks"

/** Where the bundled catalogue lives on the classpath. */
const val SEED_CATALOG_RESOURCE = "/seed/catalog.json"

/**
 * The catalogue a fresh stack starts with, so that the first screen is not empty: public-domain books from Project
 * Gutenberg, taken from Gutendex with the same rules as a real collection (`GutendexMapper` of the scraper), stored as
 * data so that starting the stack never depends on Gutendex being up.
 *
 * @property source Where and when the data was taken, for whoever reads the file.
 */
@Serializable
data class SeedCatalog(val source: String, val books: List<SeedBook>)

/**
 * One seeded book. The Gutenberg ebook number identifies it: it is the ISBN (Gutenberg books have none, the number goes
 * there by convention) and gives the address of its page, and so the record id.
 */
@Serializable
data class SeedBook(
    val gutenbergId: Int,
    val title: String,
    val authors: List<String>,
    val description: String,
    /** Who wrote the description: Gutenberg's summaries are automatically generated, so they are marked as AI. */
    val descriptionSource: String,
    val categories: List<String>,
    val language: String,
    val cover: String,
    val downloadLinks: Map<String, String>,
)

/** The book as a collection of Gutendex would hand it to the validated save path. */
fun SeedBook.toBookInfo(): BookInfo.ApiBookInfo {
    val detailUrl = "$GUTENBERG_EBOOK_URL/$gutenbergId"
    return BookInfo.ApiBookInfo(
        id = scrapedBookId(detailUrl),
        title = title,
        price = null,
        cover = cover,
        category = categories.joinToString(","),
        detailUrl = detailUrl,
        description = description,
        isbn = gutenbergId.toString(),
        authors = authors,
        publishedDate = null,
        pageCount = null,
        language = language,
        downloadLinks = downloadLinks,
        provenance = mapOf(MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI, descriptionSource)),
    )
}

/** Strict on purpose: a misspelled field in the bundled file is a mistake to catch at once, not to ignore. */
private val seedJson = Json { ignoreUnknownKeys = false }

/** Reads the bundled catalogue; fails loudly when the resource is missing or malformed. */
fun loadSeedCatalog(resource: String = SEED_CATALOG_RESOURCE): SeedCatalog {
    val stream = checkNotNull(SeedCatalog::class.java.getResourceAsStream(resource)) {
        "The catalogue seed $resource is not on the classpath"
    }
    return seedJson.decodeFromString(stream.use { it.readBytes().decodeToString() })
}
