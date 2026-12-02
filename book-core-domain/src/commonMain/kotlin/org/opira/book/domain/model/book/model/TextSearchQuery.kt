package org.opira.book.domain.model.book.model

private const val QUOTE = '"'
private const val EXCLUSION = '-'
private const val BACKSLASH = '\\'

/**
 * English words too common to be required in a search: "history of rome" must find a book that has no "of". The data is
 * mostly English; other languages are not handled. `it` is left out on purpose: it is a title.
 */
private val COMMON_WORDS = setOf("a", "an", "and", "the", "of", "in", "on", "at", "to", "for", "with", "by", "from", "or", "is", "are")

private sealed interface SearchToken {
    val text: String

    data class Word(override val text: String) : SearchToken
    data class Phrase(override val text: String) : SearchToken
    data class Exclusion(override val text: String) : SearchToken
}

/**
 * The text a reader typed, as the database's text search should read it: **every word is required**, so a search for
 * `stephen king` finds the books that have both words, not the books that have either (which, with a word like `and`,
 * is nearly every book).
 *
 * - A word is required, unless it is one of the common English words (`and`, `of`, `the`...): `love and war` requires
 *   `love` and `war`. If every word is common (`the`), they stay required, so the search still works.
 * - A phrase in double quotes stays a phrase: `"war and peace"`.
 * - A word that starts with `-` excludes the books that have it: `king -stephen`.
 *
 * The result is rebuilt from tokens, never passed through: a quote or a backslash typed inside a word is dropped and a
 * token with no letter or digit is dropped, so the result always has balanced quotes and no escape, whatever was typed.
 * Empty when nothing searchable was typed.
 */
fun textSearchQueryOf(term: String): String {
    val tokens = tokensOf(term)
    val words = tokens.filterIsInstance<SearchToken.Word>()
    val phrases = tokens.filterIsInstance<SearchToken.Phrase>()
    val required = words.filterNot { it.text.lowercase() in COMMON_WORDS }
        .ifEmpty { if (phrases.isEmpty()) words else emptyList() }
    val exclusions = tokens.filterIsInstance<SearchToken.Exclusion>()
    val positive = (required + phrases).map { quoted(it.text) }
    // An exclusion that holds a space (a backslash was inside it) is quoted, or its second part would be required.
    val negative = exclusions.map { EXCLUSION + if (' ' in it.text) quoted(it.text) else it.text }
    return (positive + negative).joinToString(" ")
}

private fun quoted(text: String): String = "$QUOTE$text$QUOTE"

private fun tokensOf(term: String): List<SearchToken> = buildList {
    var index = 0
    while (index < term.length) {
        when {
            term[index].isWhitespace() -> index++
            term[index] == QUOTE -> {
                val end = term.indexOf(QUOTE, index + 1).takeIf { it >= 0 } ?: term.length
                searchable(term.substring(index + 1, end))?.let { add(SearchToken.Phrase(it)) }
                index = end + 1
            }
            else -> {
                var end = index
                while (end < term.length && !term[end].isWhitespace() && term[end] != QUOTE) end++
                wordOrExclusion(term.substring(index, end))?.let(::add)
                index = end
            }
        }
    }
}

private fun wordOrExclusion(raw: String): SearchToken? =
    if (raw.startsWith(EXCLUSION)) {
        searchable(raw.trimStart(EXCLUSION))?.let { SearchToken.Exclusion(it) }
    } else {
        searchable(raw)?.let { SearchToken.Word(it) }
    }

/** The text with its backslashes removed and its spaces collapsed, or `null` when it has no letter or digit. */
private fun searchable(raw: String): String? = raw.replace(BACKSLASH, ' ')
    .split(' ')
    .filter { it.isNotEmpty() }
    .joinToString(" ")
    .takeIf { text -> text.any { it.isLetterOrDigit() } }
