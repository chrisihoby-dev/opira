package org.opira.book.domain.model.book.model

/** The most values of one kind (languages, categories, authors) a search accepts. */
const val MAX_FILTER_VALUES = 10

/** The filters that hold a list of values. The publication years are a range, not a list. */
enum class FilterKind { LANGUAGE, CATEGORY, AUTHOR }

/** One filter a search has, with the label to show on its chip. */
sealed interface ActiveFilter {
    val label: String

    /** One chosen language, category or author. */
    data class Value(val kind: FilterKind, val value: String, override val label: String) : ActiveFilter

    /** The publication years: a decade, or any other range. */
    data class Years(override val label: String) : ActiveFilter
}

/**
 * One line of a facet group.
 *
 * @property count books of the search with this value, `null` when the server did not count it: a chosen value that is
 * no longer among the most common ones of its group
 */
data class FacetOption(val value: String, val label: String, val count: Long?, val selected: Boolean)

private fun BookSearchFilters.valuesOf(kind: FilterKind): Set<String> = when (kind) {
    FilterKind.LANGUAGE -> languages
    FilterKind.CATEGORY -> categories
    FilterKind.AUTHOR -> authors
}

private fun BookSearchFilters.withValues(kind: FilterKind, values: Set<String>): BookSearchFilters = when (kind) {
    FilterKind.LANGUAGE -> copy(languages = values)
    FilterKind.CATEGORY -> copy(categories = values)
    FilterKind.AUTHOR -> copy(authors = values)
}

/**
 * The filters with [value] added to its kind, or taken out when it is already there. A value past the
 * [MAX_FILTER_VALUES] a search accepts is not added.
 */
fun BookSearchFilters.toggled(kind: FilterKind, value: String): BookSearchFilters {
    val current = valuesOf(kind)
    return when {
        value in current -> withValues(kind, current - value)
        current.size >= MAX_FILTER_VALUES -> this
        else -> withValues(kind, current + value)
    }
}

/** The decade (its first year) the years are exactly, or `null` when they are not one whole decade. */
val BookSearchFilters.selectedDecade: Int?
    get() = yearFrom?.takeIf { it == decadeOf(it) && yearTo == lastYearOfDecade(it) }

/** The filters with this decade chosen, or with the years cleared when it is the one already chosen. */
fun BookSearchFilters.withDecadeToggled(decade: Int): BookSearchFilters =
    if (selectedDecade == decade) copy(yearFrom = null, yearTo = null) else copy(yearFrom = decade, yearTo = lastYearOfDecade(decade))

/** The filters without this one. */
fun BookSearchFilters.without(filter: ActiveFilter): BookSearchFilters = when (filter) {
    is ActiveFilter.Value -> withValues(filter.kind, valuesOf(filter.kind) - filter.value)
    is ActiveFilter.Years -> copy(yearFrom = null, yearTo = null)
}

/** The language as a reader names it: its English name, or its code in capitals when the table has no name. */
fun languageLabelOf(code: String): String = languageNameOf(code) ?: code.uppercase()

private fun yearsLabelOf(filters: BookSearchFilters): String? {
    val from = filters.yearFrom
    val to = filters.yearTo
    val decade = filters.selectedDecade
    return when {
        decade != null -> "${decade}s"
        from != null && to != null -> if (from == to) "$from" else "$from to $to"
        from != null -> "From $from"
        to != null -> "Until $to"
        else -> null
    }
}

/**
 * The filters a search has, one chip each: the chosen languages, categories and authors, then the years. A category
 * takes the label the facets give it (`Science Fiction` for the key `science fiction`).
 */
fun BookSearchFilters.active(facets: BookFacets?): List<ActiveFilter> = buildList {
    languages.forEach { add(ActiveFilter.Value(FilterKind.LANGUAGE, it, languageLabelOf(it))) }
    categories.forEach { key ->
        val label = facets?.categories?.firstOrNull { it.value == key }?.label ?: categoryLabelOf(key)
        add(ActiveFilter.Value(FilterKind.CATEGORY, key, label))
    }
    authors.forEach { add(ActiveFilter.Value(FilterKind.AUTHOR, it, it)) }
    yearsLabelOf(this@active)?.let { add(ActiveFilter.Years(it)) }
}

/**
 * The lines of one group, in the order of the server, with the chosen ones marked. A chosen value the server no longer
 * lists is put first (each facet ignores its own filter, so a value can fall out of the top, but it must stay visible
 * to be removed). A listed value keeps its place when chosen, so the line under the finger does not move.
 */
private fun optionsOf(
    buckets: List<FacetBucket>,
    selected: Set<String>,
    labelOf: (FacetBucket) -> String,
    labelOfValue: (String) -> String,
): List<FacetOption> {
    val listed = buckets.mapTo(mutableSetOf()) { it.value }
    val unlisted = selected.filter { it !in listed }.map { FacetOption(it, labelOfValue(it), count = null, selected = true) }
    return unlisted + buckets.map { FacetOption(it.value, labelOf(it), it.count, it.value in selected) }
}

/** The lines of the language, category or author group for these filters. */
fun BookFacets.optionsFor(kind: FilterKind, filters: BookSearchFilters): List<FacetOption> = when (kind) {
    FilterKind.LANGUAGE -> optionsOf(languages, filters.languages, { languageLabelOf(it.value) }, ::languageLabelOf)
    FilterKind.CATEGORY -> optionsOf(categories, filters.categories, { it.label }, ::categoryLabelOf)
    FilterKind.AUTHOR -> optionsOf(authors, filters.authors, { it.label }, { it })
}

/** The lines of the decade group: the decade of the years is chosen, and there is at most one. */
fun BookFacets.decadeOptions(filters: BookSearchFilters): List<FacetOption> {
    val chosen = filters.selectedDecade?.let { setOf(it.toString()) }.orEmpty()
    return optionsOf(decades, chosen, { it.label }, { "${it}s" })
}
