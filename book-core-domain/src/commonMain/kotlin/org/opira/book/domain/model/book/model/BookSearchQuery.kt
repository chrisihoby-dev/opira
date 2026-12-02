package org.opira.book.domain.model.book.model

sealed interface BookSourceFilter {
    data object All : BookSourceFilter
    data object ScrapedOnly : BookSourceFilter
    data object ApiOnly : BookSourceFilter
}

/**
 * What the valid-book search keeps, besides the search term and the source. A value inside one list is any-of, the
 * lists and the years are all-of: `languages = {en, fr}` and `yearFrom = 1990` mean "English or French, and published
 * in 1990 or later". Only the valid-book search uses it.
 *
 * @property languages ISO 639-1 codes, see [toLanguageCodeOrNull]
 * @property categories category keys, see [categoryKeyOf]
 * @property authors author names, matched exactly
 * @property yearFrom first publication year kept (see [publishedYearOrNull])
 * @property yearTo last publication year kept
 */
data class BookSearchFilters(
    val languages: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val authors: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
) {
    val isEmpty: Boolean
        get() = languages.isEmpty() && categories.isEmpty() && authors.isEmpty() && yearFrom == null && yearTo == null
}

/**
 * @property filters for the valid-book search: what else a book must match
 * @property missing for the erroneous list: keep the records that have **all** of these problems (the field is missing)
 * @property present for the erroneous list: keep the records that do **not** have these problems (the field is there)
 * @property afterId start after this record (the id of a listed record) instead of at the beginning, so "the next one"
 * does not depend on how many records come before it. An unknown id means no cursor. The valid-book search honors it
 * only when browsing, without a search term: a text-ranked list has no stable position to continue from.
 */
data class BookSearchQuery(
    val searchTerm: String,
    val page: Int,
    val pageSize: Int,
    val sourceFilter: BookSourceFilter = BookSourceFilter.All,
    val missing: Set<MissingField> = emptySet(),
    val present: Set<MissingField> = emptySet(),
    val afterId: String? = null,
    val filters: BookSearchFilters = BookSearchFilters(),
)
