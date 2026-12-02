package org.opira.book.domain.model.book.model

/** How many values a facet lists: the most common ones. */
const val FACET_BUCKET_LIMIT = 20

/** What separates a category heading from its subdivision: `Dinosaurs -- Juvenile literature`. */
const val CATEGORY_SUBDIVISION = " -- "

/**
 * One value of a facet and how many books of the current search have it.
 *
 * @property value what to send back as a filter
 * @property count books of the current search with this value
 * @property label what to show, when it differs from [value]
 */
data class FacetBucket(val value: String, val count: Long, val label: String = value)

/**
 * The counts a search offers to narrow it. Each facet ignores its own filter and applies the others, so a reader who
 * chose `en` still sees the other languages with the counts they would have.
 *
 * @property languages ISO 639-1 codes
 * @property decades every decade that has books, oldest first, the first year of each as text (`1990`); filter one with
 * `yearFrom` that value and `yearTo` [lastYearOfDecade]
 * @property categories category keys, see [categoryKeyOf]
 * @property authors author names
 */
data class BookFacets(
    val languages: List<FacetBucket>,
    val decades: List<FacetBucket>,
    val categories: List<FacetBucket>,
    val authors: List<FacetBucket>,
)

/**
 * The key two spellings of a category share: the heading before the subdivision, trimmed and lower-cased.
 * `Dinosaurs -- Juvenile literature` is listed under `dinosaurs`, `fiction` and `Fiction` under `fiction`.
 * Empty when the category is blank.
 */
fun categoryKeyOf(category: String): String = category.substringBefore(CATEGORY_SUBDIVISION).trim().lowercase()

/** The category heading as a person reads it: a heading written all in lower case gets a capital letter. */
fun categoryLabelOf(category: String): String {
    val heading = category.substringBefore(CATEGORY_SUBDIVISION).trim()
    return if (heading == heading.lowercase()) heading.replaceFirstChar { it.uppercase() } else heading
}

/**
 * The raw stored values that [code] stands for, from the distinct values the database holds. A filter on a language
 * compares against these spellings (`en`, `eng`, `English`) because the database stores them as they came.
 */
fun languageSpellingsOf(code: String, storedValues: Collection<String?>): Set<String> =
    storedValues.filterNotNull().filterTo(mutableSetOf()) { it.toLanguageCodeOrNull() == code }

/**
 * Merges the counts of the stored spellings of each language into one count per ISO 639-1 code. A stored value that
 * cannot be told (missing, `und`, unknown) is not listed: it is not a language a reader can pick.
 */
fun mergeLanguageCounts(storedCounts: Map<String?, Long>): List<FacetBucket> = storedCounts.entries
    .mapNotNull { (stored, count) -> stored.toLanguageCodeOrNull()?.let { code -> code to count } }
    .groupBy({ it.first }, { it.second })
    .map { (code, counts) -> FacetBucket(value = code, count = counts.sum()) }
    .topBuckets()

/** The most common buckets first (ties by value, so the order is stable), at most [FACET_BUCKET_LIMIT]. */
fun List<FacetBucket>.topBuckets(): List<FacetBucket> =
    sortedWith(compareByDescending<FacetBucket> { it.count }.thenBy { it.value }).take(FACET_BUCKET_LIMIT)
