package org.opira.book.evaluation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.opira.book.domain.model.book.model.BookToFix

/**
 * The books the fixer is evaluated on (`src/test/resources/evaluation/golden-set.json`).
 *
 * - `masked` entries are valid books with the fields of the scenario blanked on purpose, so the true values are known.
 *   They are an optimistic test: the books are well known to the catalogs.
 * - `real` entries are real failures. They have no ground truth; they show how often a proposal can be made at all.
 */
@Serializable
data class GoldenSet(val description: String, val entries: List<GoldenEntry>)

@Serializable
data class GoldenEntry(
    val set: String,
    val scenario: String,
    val origin: String? = null,
    val stored: GoldenBook,
    val truth: GoldenTruth? = null,
)

@Serializable
data class GoldenBook(
    val id: String,
    val title: String? = null,
    val cover: String? = null,
    val description: String? = null,
    val isbn: String? = null,
    val authors: List<String> = emptyList(),
    val language: String? = null,
    val publishedDate: String? = null,
    val detailUrl: String? = null,
)

@Serializable
data class GoldenTruth(val title: String, val isbn: String, val authors: List<String>)

internal val evaluationJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    encodeDefaults = true
}

internal fun loadGoldenSet(): GoldenSet {
    val stream = checkNotNull(GoldenSet::class.java.getResourceAsStream("/evaluation/golden-set.json")) {
        "golden-set.json is missing from the test resources"
    }
    return evaluationJson.decodeFromString(GoldenSet.serializer(), stream.bufferedReader(Charsets.UTF_8).readText())
}

internal fun GoldenBook.toBookToFix() = BookToFix(
    id = id, title = title, cover = cover, description = description, isbn = isbn, authors = authors,
    language = language, publishedDate = publishedDate, detailUrl = detailUrl,
)
