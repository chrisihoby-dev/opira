package org.opira.book.domain.model.book.model

/** The printing era. A year before it (the data holds a `1111`) is a defect, not a publication year. */
const val MIN_PUBLICATION_YEAR = 1450

/** A far upper bound: announced titles carry years a few years ahead, anything beyond is a defect. */
const val MAX_PUBLICATION_YEAR = 2100

private const val YEARS_PER_DECADE = 10

/**
 * Where the year sits in a stored publication date: at the start (`2004`, `2004-05-01`, `2014-03-13T00:00:00+01:00`) or
 * at the end (`May 1, 2004`). The scraped and the catalog sources write both. The database query uses this same pattern
 * (group 1 is the year at the start, group 2 the year at the end), so the two cannot disagree.
 */
const val PUBLISHED_YEAR_PATTERN: String = """^\s*(\d{4})|(\d{4})\s*$"""

private val PUBLISHED_YEAR = Regex(PUBLISHED_YEAR_PATTERN)

/** The publication year of a stored date, or `null` when there is none or it is outside the printing era. */
fun publishedYearOrNull(published: String?): Int? = published
    ?.let(PUBLISHED_YEAR::find)
    ?.let { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }
    ?.toIntOrNull()
    ?.takeIf { it in MIN_PUBLICATION_YEAR..MAX_PUBLICATION_YEAR }

/** The first year of the decade of [year]: 1994 is in the decade 1990. */
fun decadeOf(year: Int): Int = year / YEARS_PER_DECADE * YEARS_PER_DECADE

/** The last year of the decade that starts at [decade]. */
fun lastYearOfDecade(decade: Int): Int = decade + YEARS_PER_DECADE - 1
