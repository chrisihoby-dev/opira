package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Accumulators
import com.mongodb.client.model.Aggregates
import com.mongodb.client.model.Facet
import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import com.mongodb.client.model.Sorts
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import org.bson.Document
import org.bson.conversions.Bson
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.CATEGORY_SUBDIVISION
import org.opira.book.domain.model.book.model.FACET_BUCKET_LIMIT
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.categoryLabelOf
import org.opira.book.domain.model.book.model.decadeOf
import org.opira.book.domain.model.book.model.MAX_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.MIN_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.mergeLanguageCounts
import org.opira.book.domain.model.book.model.topBuckets
import org.opira.bookapi.application.adapters.outbound.persistence.model.Book
import org.slf4j.LoggerFactory

private const val FACET_MAX_TIME_MS = 5_000L
private const val COUNT = "n"
private const val LABEL = "label"
private const val FIELD_CATEGORIES = "\$categories"
private const val FIELD_AUTHORS = "\$authors"

private val facetsLogger = LoggerFactory.getLogger(MongoBookFacets::class.java)

/**
 * The counts that narrow a valid-book search: languages, decades, categories and authors.
 *
 * One aggregation: the search term and the source narrow the books first (a text match has to come first), then every
 * facet applies the filters of the other dimensions. A facet therefore shows what choosing another value would give,
 * not only what is left of the value already chosen. Language and publication year are worked out here from what is
 * stored, so no field was added to the books.
 */
class MongoBookFacets(database: MongoDatabase) {
    private val bookCollection: MongoCollection<Book> = database.getCollection<Book>("books")

    /** The facets for [query], or `null` when the database cannot compute them: the results are served without them. */
    suspend fun fetchFacets(query: BookSearchQuery): BookFacets? = try {
        computeFacets(query)
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        facetsLogger.warn("Facets could not be computed: {}", e::class.simpleName)
        null
    }

    private suspend fun computeFacets(query: BookSearchQuery): BookFacets {
        val filters = bookCollection.resolveFilters(query.filters)
        val narrowing = listOfNotNull(searchTermFilter(query.searchTerm), sourceFilterOf(query.sourceFilter))
        val facets = Aggregates.facet(
            Facet("languages", branch(filters, FacetDimension.LANGUAGE, languageStages())),
            Facet("years", branch(filters, FacetDimension.YEAR, yearStages())),
            Facet("categories", branch(filters, FacetDimension.CATEGORY, categoryStages())),
            Facet("authors", branch(filters, FacetDimension.AUTHOR, authorStages())),
        )
        val pipeline = listOfNotNull(
            narrowing.takeIf { it.isNotEmpty() }?.let { Aggregates.match(Filters.and(it)) },
            facets,
        )
        val answer = bookCollection.withDocumentClass<Document>()
            .aggregate(pipeline)
            .maxTime(FACET_MAX_TIME_MS)
            .firstOrNull() ?: Document()
        return BookFacets(
            languages = mergeLanguageCounts(answer.rows("languages").associate { it.value("_id") to it.count() }),
            decades = decadesOf(answer.rows("years")),
            categories = answer.rows("categories").mapNotNull(::categoryBucket).topBuckets(),
            authors = answer.rows("authors").mapNotNull { row ->
                row.value("_id")?.let { FacetBucket(value = it, count = row.count()) }
            }.topBuckets(),
        )
    }

    /** The books a facet counts: those that meet every filter but the facet's own, then the facet's own stages. */
    private fun branch(filters: ResolvedBookFilters, dimension: FacetDimension, stages: List<Bson>): List<Bson> {
        val conditions = filters.conditions(excluding = dimension)
        return listOfNotNull(conditions.takeIf { it.isNotEmpty() }?.let { Aggregates.match(Filters.and(it)) }) + stages
    }

    private fun languageStages(): List<Bson> = listOf(
        Aggregates.group("\$language", Accumulators.sum(COUNT, 1)),
    )

    /** One group per year (at most a few hundred); the domain puts the years into decades. */
    private fun yearStages(): List<Bson> = listOf(
        Aggregates.project(Projections.computed("year", PUBLISHED_YEAR_EXPRESSION)),
        Aggregates.match(Filters.and(Filters.gte("year", MIN_PUBLICATION_YEAR), Filters.lte("year", MAX_PUBLICATION_YEAR))),
        Aggregates.group("\$year", Accumulators.sum(COUNT, 1)),
    )

    /**
     * Counts books, not occurrences: a book that lists `Physics -- Problems` and `physics` counts once under `physics`.
     * The key is the heading before the subdivision, lower-cased; the label is the heading as one book wrote it.
     */
    private fun categoryStages(): List<Bson> {
        val heading = Document(
            $$"$trim",
            Document("input", Document($$"$arrayElemAt", listOf(Document($$"$split", listOf(FIELD_CATEGORIES, CATEGORY_SUBDIVISION)), 0))),
        )
        return listOf(
            Aggregates.unwind(FIELD_CATEGORIES),
            Aggregates.project(
                Projections.fields(
                    Projections.computed("heading", heading),
                    Projections.computed("key", Document($$"$toLower", heading)),
                ),
            ),
            Aggregates.match(Filters.ne("key", "")),
            Aggregates.group(
                Document("key", "\$key").append("book", "\$_id"),
                Accumulators.first(LABEL, "\$heading"),
            ),
            Aggregates.group("\$_id.key", Accumulators.sum(COUNT, 1), Accumulators.first(LABEL, "\$$LABEL")),
            Aggregates.sort(Sorts.orderBy(Sorts.descending(COUNT), Sorts.ascending("_id"))),
            Aggregates.limit(FACET_BUCKET_LIMIT),
        )
    }

    /** Counts books, not occurrences: a book that lists an author twice counts once, as filtering by that author does. */
    private fun authorStages(): List<Bson> = listOf(
        Aggregates.unwind(FIELD_AUTHORS),
        Aggregates.match(Filters.ne("authors", "")),
        Aggregates.group(Document("author", FIELD_AUTHORS).append("book", "\$_id")),
        Aggregates.group("\$_id.author", Accumulators.sum(COUNT, 1)),
        Aggregates.sort(Sorts.orderBy(Sorts.descending(COUNT), Sorts.ascending("_id"))),
        Aggregates.limit(FACET_BUCKET_LIMIT),
    )

    private fun categoryBucket(row: Document): FacetBucket? {
        val key = row.value("_id") ?: return null
        return FacetBucket(value = key, count = row.count(), label = categoryLabelOf(row.value(LABEL) ?: key))
    }

    /** Every decade that has books, oldest first; the database answered with one count per year. */
    private fun decadesOf(rows: List<Document>): List<FacetBucket> = rows
        .mapNotNull { row -> (row["_id"] as? Number)?.toInt()?.let { year -> decadeOf(year) to row.count() } }
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
        .map { (decade, counts) -> FacetBucket(value = decade.toString(), count = counts.sum(), label = "${decade}s") }

    private fun Document.rows(name: String): List<Document> = getList(name, Document::class.java).orEmpty()

    private fun Document.value(name: String): String? = this[name] as? String

    private fun Document.count(): Long = (this[COUNT] as? Number)?.toLong() ?: 0L
}
