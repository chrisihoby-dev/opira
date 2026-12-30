package org.opira.mobile.presentation

import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.languageLabelOf
import org.opira.book.domain.model.book.model.publishedYearOrNull
import org.opira.book.domain.model.book.model.toLanguageCodeOrNull

private const val FACT_SEPARATOR = " · "
private const val ONE_PAGE = 1

/**
 * The year, the length and the language of a book on one line, `1865 · 96 pages · English`. What is not known is left
 * out, never guessed, and the line is empty when nothing is. The web app writes the same line (`book-facts.utils.ts`).
 */
fun BookSummaryItem.factsLine(): String = listOfNotNull(
    publishedYearOrNull(publishedDate)?.toString(),
    pageCount?.takeIf { it > 0 }?.let { if (it == ONE_PAGE) "1 page" else "$it pages" },
    language.toLanguageCodeOrNull()?.let(::languageLabelOf),
).joinToString(FACT_SEPARATOR)
