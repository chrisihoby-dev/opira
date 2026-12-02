package org.opira.bookapi.application.adapters.inbound.book.handler

import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.categoryKeyOf
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull
import org.opira.common.routes.BookSearchRouting.Books

private const val MAX_SEARCH_TERM_LENGTH = 200
private const val MAX_PAGE = 100_000
private const val MAX_PAGE_SIZE = 100
private const val MAX_FILTER_VALUES = 10
private const val MAX_FILTER_VALUE_LENGTH = 200
private const val MIN_YEAR = 1
private const val MAX_YEAR = 9_999
private val OBJECT_ID = Regex("[0-9a-fA-F]{24}")

/**
 * What is wrong with the parameters of a book search, or `null` when they are fine. The search is public, so every
 * size is bounded here and a bad value is a client error (400), never passed to the database. The messages never repeat
 * what the client sent.
 */
internal fun Books.invalidSearchParameter(): String? {
    val term = searchTerm.orEmpty()
    val cursor = afterId
    return when {
        term.length > MAX_SEARCH_TERM_LENGTH -> "searchTerm is too long: at most $MAX_SEARCH_TERM_LENGTH characters."
        page !in 0..MAX_PAGE -> "page must be between 0 and $MAX_PAGE."
        pageSize !in 1..MAX_PAGE_SIZE -> "pageSize must be between 1 and $MAX_PAGE_SIZE."
        cursor != null && !OBJECT_ID.matches(cursor) -> "afterId is not a valid id."
        cursor != null && term.isNotEmpty() -> "afterId can only continue a listing without a searchTerm."
        else -> invalidFilter() ?: invalidYears()
    }
}

private fun Books.invalidFilter(): String? = when {
    listOf(language, category, author).any { it.size > MAX_FILTER_VALUES } ->
        "At most $MAX_FILTER_VALUES values of each of language, category and author."
    (language + category + author).any { it.isBlank() || it.length > MAX_FILTER_VALUE_LENGTH } ->
        "A language, a category or an author is 1 to $MAX_FILTER_VALUE_LENGTH characters."
    language.any { it.toLanguageCodeOrNull() == null } ->
        "Unknown language. Use a code such as en, or an English name such as English."
    category.any { categoryKeyOf(it).isEmpty() } -> "A category cannot be blank."
    else -> null
}

private fun Books.invalidYears(): String? {
    val from = yearFrom
    val to = yearTo
    return when {
        listOfNotNull(from, to).any { it !in MIN_YEAR..MAX_YEAR } -> "A year must be between $MIN_YEAR and $MAX_YEAR."
        from != null && to != null && from > to -> "yearFrom is after yearTo."
        else -> null
    }
}

/** The filters the parameters ask for: languages as ISO 639-1 codes, categories as keys, authors trimmed. */
internal fun Books.toFilters(): BookSearchFilters = BookSearchFilters(
    languages = language.mapNotNull { it.toLanguageCodeOrNull() }.toSet(),
    categories = category.map(::categoryKeyOf).filter { it.isNotEmpty() }.toSet(),
    authors = author.map(String::trim).filter { it.isNotEmpty() }.toSet(),
    yearFrom = yearFrom,
    yearTo = yearTo,
)
