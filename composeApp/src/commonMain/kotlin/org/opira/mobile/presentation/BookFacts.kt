package org.opira.mobile.presentation

import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.languageLabelOf
import org.opira.book.domain.model.book.model.publishedYearOrNull
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull
import org.opira.book.domain.model.book.model.toValidIsbnOrNull

private const val FACT_SEPARATOR = " · "
private const val ONE_PAGE = 1

/** The facts of a book in a list, see [factsLine]. */
fun BookSummaryItem.factsLine(): String = factsLine(publishedDate, pageCount, language)

/** The facts of a book on its own page, see [factsLine]. */
fun BookItem.factsLine(): String = factsLine(publishedDate, pageCount, language)

/**
 * The ISBN to show, or `null` when the source's number is not one: Project Gutenberg's own numbers (`1342`) are kept in
 * the same field, and a reader must not take them for an ISBN.
 */
fun BookItem.shownIsbn(): String? = isbn?.toValidIsbnOrNull()

/**
 * The year, the length and the language of a book on one line, `1865 · 96 pages · English`. What is not known is left
 * out, never guessed, and the line is empty when nothing is. The web app writes the same line (`book-facts.utils.ts`).
 */
private fun factsLine(publishedDate: String?, pageCount: Int?, language: String?): String = listOfNotNull(
    publishedYearOrNull(publishedDate)?.toString(),
    pageCount?.takeIf { it > 0 }?.let { if (it == ONE_PAGE) "1 page" else "$it pages" },
    language.toLanguageCodeOrNull()?.let(::languageLabelOf),
).joinToString(FACT_SEPARATOR)
