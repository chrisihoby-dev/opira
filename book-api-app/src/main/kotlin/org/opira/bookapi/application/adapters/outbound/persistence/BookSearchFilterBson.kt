package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.client.model.Filters
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import com.mongodb.client.model.Filters.or
import com.mongodb.client.model.Filters.text
import com.mongodb.kotlin.client.coroutine.MongoCollection
import kotlinx.coroutines.flow.toList
import org.bson.BsonType
import org.bson.Document
import org.bson.conversions.Bson
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.CATEGORY_SUBDIVISION
import org.opira.book.domain.model.book.model.MAX_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.MIN_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.PUBLISHED_YEAR_PATTERN
import org.opira.book.domain.model.book.model.categoryKeyOf
import org.opira.book.domain.model.book.model.languageSpellingsOf
import org.opira.book.domain.model.book.model.textSearchQueryOf
import org.opira.bookapi.application.adapters.outbound.persistence.model.Book
import java.util.regex.Pattern

private const val FIELD_PUBLISHED_DATE = "\$publishedDate"
private const val FIELD_CAPTURES = "\$\$found.captures"
private const val FIRST_CAPTURE = 0
private const val SECOND_CAPTURE = 1

/** The facets of a search. A facet counts the books that match every filter except its own. */
internal enum class FacetDimension { LANGUAGE, CATEGORY, AUTHOR, YEAR }

/** The stored publication date when it is text, otherwise nothing: a date that is not text must not fail the query. */
private val publishedText = Document(
    $$"$cond",
    listOf(
        Document($$"$eq", listOf(Document($$"$type", FIELD_PUBLISHED_DATE), "string")),
        FIELD_PUBLISHED_DATE,
        null,
    ),
)

private val foundYear = Document(
    $$"$regexFind",
    Document("input", publishedText).append("regex", PUBLISHED_YEAR_PATTERN),
)

private fun capture(index: Int) = Document($$"$arrayElemAt", listOf(FIELD_CAPTURES, index))

/**
 * The publication year of a book, computed in the database from the stored text with the same pattern the domain uses
 * (`publishedYearOrNull`): the first capture is a year at the start, the second a year at the end. `null` when there is
 * none.
 */
internal val PUBLISHED_YEAR_EXPRESSION: Document = Document(
    $$"$convert",
    Document()
        .append(
            "input",
            Document(
                $$"$let",
                Document("vars", Document("found", foundYear))
                    .append("in", Document($$"$ifNull", listOf(capture(FIRST_CAPTURE), capture(SECOND_CAPTURE)))),
            ),
        )
        .append("to", "int")
        .append("onError", null)
        .append("onNull", null),
)

/**
 * The search term as a filter: a text match, or the exact ISBN, or the exact id. `null` for no term.
 *
 * The text match requires every word (see [textSearchQueryOf]); the ISBN and the id are compared with the term as it
 * was typed. The results and the facets both build their filter here, so they always describe the same books.
 */
internal fun searchTermFilter(term: String): Bson? {
    if (term.isEmpty()) return null
    val textMatch = text(textSearchQueryOf(term))
    val objectId = catch({ ObjectId(term) }) { null }
    return if (objectId != null) {
        or(textMatch, eq("isbn", term), eq("_id", objectId))
    } else {
        or(textMatch, eq("isbn", term))
    }
}

/** The source as a filter, `null` for every source. A book stored without a source is a scraped one. */
internal fun sourceFilterOf(filter: BookSourceFilter): Bson? = when (filter) {
    BookSourceFilter.All -> null
    BookSourceFilter.ScrapedOnly -> or(eq("source", "SCRAP"), exists("source", false))
    BookSourceFilter.ApiOnly -> eq("source", "API")
}

/**
 * The filters of a search made ready for the database. The language filter is already resolved to the spellings the
 * database holds (`en`, `eng`, `English`), because they are stored as they came.
 */
internal class ResolvedBookFilters(
    private val filters: BookSearchFilters,
    private val languageSpellings: Set<String>,
) {
    /**
     * The conditions a book must meet, one per filter that is set. With [excluding], the filter of that dimension is
     * left out: the counts of a facet do not narrow themselves.
     */
    fun conditions(excluding: FacetDimension? = null): List<Bson> = buildList {
        if (excluding != FacetDimension.LANGUAGE && filters.languages.isNotEmpty()) {
            add(Filters.`in`("language", languageSpellings))
        }
        if (excluding != FacetDimension.CATEGORY) categoryCondition()?.let(::add)
        if (excluding != FacetDimension.AUTHOR && filters.authors.isNotEmpty()) {
            add(Filters.`in`("authors", filters.authors))
        }
        if (excluding != FacetDimension.YEAR) yearCondition()?.let(::add)
    }

    private fun categoryCondition(): Bson? {
        val keys = filters.categories.map(::categoryKeyOf).filter { it.isNotEmpty() }
        return keys.takeIf { it.isNotEmpty() }?.map(::categoryFilter)?.let { or(it) }
    }

    /** A book with no year, or one outside the printing era, is never inside a range. */
    private fun yearCondition(): Bson? {
        if (filters.yearFrom == null && filters.yearTo == null) return null
        val from = (filters.yearFrom ?: MIN_PUBLICATION_YEAR).coerceAtLeast(MIN_PUBLICATION_YEAR)
        val to = (filters.yearTo ?: MAX_PUBLICATION_YEAR).coerceAtMost(MAX_PUBLICATION_YEAR)
        return Filters.expr(
            Document(
                $$"$and",
                listOf(
                    Document($$"$gte", listOf(PUBLISHED_YEAR_EXPRESSION, from)),
                    Document($$"$lte", listOf(PUBLISHED_YEAR_EXPRESSION, to)),
                ),
            ),
        )
    }
}

/**
 * Matches a category by its key: the heading alone or followed by a subdivision, whatever the case. The key is quoted,
 * so it can never act as a pattern.
 */
private fun categoryFilter(key: String): Bson =
    Filters.regex("categories", "^\\s*" + Pattern.quote(key) + "\\s*(" + CATEGORY_SUBDIVISION + ".*)?$", "is")

/**
 * Resolves the filters against what the database holds. Only a language filter needs the database: it reads the
 * distinct stored languages to find every spelling of the chosen ones.
 */
internal suspend fun MongoCollection<Book>.resolveFilters(filters: BookSearchFilters): ResolvedBookFilters {
    if (filters.languages.isEmpty()) return ResolvedBookFilters(filters, emptySet())
    val stored = distinct<String>("language", Filters.type("language", BsonType.STRING)).toList()
    val spellings = filters.languages.flatMapTo(mutableSetOf()) { languageSpellingsOf(it, stored) }
    return ResolvedBookFilters(filters, spellings)
}
