package org.opira.bookapi.application.adapters.outbound.persistence

import com.mongodb.client.model.Aggregates
import com.mongodb.client.model.Filters
import com.mongodb.client.model.Projections
import com.mongodb.client.model.Sorts
import com.mongodb.client.model.UpdateOneModel
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.conversions.Bson
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.BookErrorDetail
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.ErroneousBookItem
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.ErroneousBookSummaryItem
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.model.InfrastructureErrorItem
import org.opira.book.domain.model.book.model.InfrastructureErrorSummaryItem
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.PageParsingErrorItem
import org.opira.book.domain.model.book.model.PageParsingErrorSummaryItem
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.book.domain.model.book.model.ValidationFailedItem
import org.opira.book.domain.model.book.model.ValidationFailedSummaryItem
import org.opira.book.domain.model.book.model.ValidationMessages
import org.opira.book.domain.model.book.model.textSearchQueryOf
import org.opira.book.domain.model.book.model.validationMessage
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.outbound.persistence.mappers.collectedBookInfosToBookCollectionDb
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookCollectionDb
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailure
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType
import org.opira.bookapi.application.adapters.outbound.persistence.model.BrutBook
import org.slf4j.LoggerFactory

private const val INFRA_ERROR = "Infra error"
private const val UNKNOWN_ERROR = "Unknown error"
private const val SOURCE_SCRAP = "SCRAP"
private const val SOURCE_API = "API"
private const val PAGE_PARSING_ERROR_TYPE = "PAGE_PARSING_ERROR"
private const val GENERIC_EXTERNAL_TYPE = "GENERIC_EXTERNAL"

/**
 * One row of the bulk-enrichment queue: the id of a failure row and the stored record it points to.
 * [failureId] is what the queue cursor is made of: it stays valid after the row is deleted.
 */
data class EnrichmentCandidate(val failureId: String, val item: ErroneousBookItem)

/**
 * A page of the bulk-enrichment queue. [lastFailureId] is the cursor to continue from; it is `null` only when the
 * queue is exhausted. A row whose record is gone is skipped from [candidates] but still moves the cursor.
 */
data class EnrichmentBatch(val candidates: List<EnrichmentCandidate>, val lastFailureId: String?)

/**
 * The source's own cover link, kept next to a copied cover. A scrape that carries one writes it. A scrape whose cover
 * is the source's link again (copying switched off, or the copy failed) removes it. A scrape without a cover leaves
 * both alone, like any absent value.
 */
private fun originalCoverUpdate(brut: BrutBook): Bson? = when {
    !brut.originalCover.isNullOrBlank() -> Updates.set("brut.originalCover", brut.originalCover)
    brut.cover.isValidHttpUrl() -> Updates.unset("brut.originalCover")
    else -> null
}

class MongoCollectedBookRepository(database: MongoDatabase) {
    private val logger = LoggerFactory.getLogger(MongoCollectedBookRepository::class.java)

    private val booksCollectionCollectionDb: MongoCollection<BookCollectionDb> =
        database.getCollection<BookCollectionDb>("collected-books")

    private val bookFailureCollection: MongoCollection<BookFailure> =
        database.getCollection<BookFailure>("book-failures")

    /**
     * Retrieves books and URLs that have associated failures during the scraping process.
     *
     * Uses a native MongoDB aggregation pipeline with `$lookup` to join `book-failures` and `collected-books`,
     * performing filtering, text search across domains, and pagination directly in the database.
     */
    suspend fun findErroneousBooks(
        query: BookSearchQuery,
    ): SearchResultModel = try {
        findErroneousBooksInternal(query)
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        GenericExternalError(INFRA_ERROR, e.message ?: UNKNOWN_ERROR)
    }

    private suspend fun findErroneousBooksInternal(
        query: BookSearchQuery
    ): SearchResultModel {
        val matchFilters = mutableListOf<Bson>()

        // 1. Source filter
        sourceFilter(query.sourceFilter)?.let { matchFilters.add(it) }

        // 2. Filter by search term if provided
        if (query.searchTerm.isNotEmpty()) matchFilters.add(searchTermFilter(query.searchTerm))

        // 3. Filter by what is missing (all of `missing`) and by what is there (none of `present`)
        matchFilters += missingFieldFilters(query)

        val matchFilter = when (matchFilters.size) {
            0 -> Filters.empty()
            1 -> matchFilters.first()
            else -> Filters.and(matchFilters)
        }

        // 4. Fast indexed count (of the whole filter: a cursor only moves the start of the page)
        val totalCount = bookFailureCollection.countDocuments(matchFilter)
        val totalPages = if (totalCount == 0L) 0 else ((totalCount + query.pageSize - 1) / query.pageSize).toInt()

        // 5. Streamlined indexed pipeline without $facet
        val skipCount = query.page * query.pageSize
        val pageFilter = cursorFilter(query.afterId)?.let { Filters.and(matchFilter, it) } ?: matchFilter
        val pipeline = listOf(
            Aggregates.match(pageFilter),
            Aggregates.sort(Sorts.descending("_id")),
            Aggregates.skip(skipCount),
            Aggregates.limit(query.pageSize),
            Aggregates.lookup(
                "collected-books",
                "bookId",
                "brut.bookId",
                "bookDocs"
            )
        )

        val rawResults = bookFailureCollection.aggregate<Document>(pipeline).toList()
        val paginatedItems = rawResults.mapNotNull(::documentToErroneousBookSummaryItem)

        return ErroneousBookResult(
            currentPage = query.page,
            pageSize = query.pageSize,
            totalCount = totalCount,
            totalPages = totalPages,
            hasNext = query.page < totalPages - 1,
            hasPrevious = query.page > 0,
            erroneousBooks = paginatedItems,
        )
    }

    /**
     * The failure rows a search term describes: those whose stored record matches it (title, authors, description, ISBN),
     * those whose own text matches it (the error messages), and the one with exactly that record id or that url.
     *
     * The text match requires every word (see [textSearchQueryOf]): `love and war` finds what has both `love` and `war`,
     * not what has either, which with a word like `and` is most of the 200,000 rows. The id and the url are compared
     * with the term as it was typed. There is no fallback when the text index is missing: that is an error the
     * caller sees, not a slower search with another rule.
     */
    private suspend fun searchTermFilter(term: String): Bson {
        val text = textSearchQueryOf(term)
        val textMatches = if (text.isEmpty()) {
            emptyList()
        } else {
            listOfNotNull(
                bookIdsMatching(text).takeIf { it.isNotEmpty() }?.let { Filters.`in`("bookId", it) },
                failureIdsMatching(text).takeIf { it.isNotEmpty() }?.let { Filters.`in`("_id", it) },
            )
        }
        return Filters.or(textMatches + Filters.eq("bookId", term) + Filters.eq("url", term))
    }

    /** The ids of the stored records whose text matches [text] (a query from [textSearchQueryOf]). */
    private suspend fun bookIdsMatching(text: String): List<String> = booksCollectionCollectionDb
        .withDocumentClass<Document>()
        .find(Filters.text(text))
        .projection(Projections.include("brut.bookId"))
        .toList()
        .mapNotNull { doc -> doc.get("brut", Document::class.java)?.getString("bookId") }

    /** The ids of the failure rows whose own text (the error messages) matches [text]. */
    private suspend fun failureIdsMatching(text: String): List<ObjectId> = bookFailureCollection
        .withDocumentClass<Document>()
        .find(Filters.text(text))
        .projection(Projections.include("_id"))
        .toList()
        .mapNotNull { doc -> doc.getObjectId("_id") }

    private fun sourceFilter(filter: BookSourceFilter): Bson? = when (filter) {
        is BookSourceFilter.All -> null
        is BookSourceFilter.ScrapedOnly -> Filters.eq("source", SOURCE_SCRAP)
        is BookSourceFilter.ApiOnly -> Filters.eq("source", SOURCE_API)
    }

    private fun missingFieldFilters(query: BookSearchQuery): List<Bson> = missingFieldFilters(query.missing, query.present)

    /** The stored text is one of the seven validation messages, written once in the domain (see [ValidationMessages]). */
    private fun missingFieldFilters(missing: Set<MissingField>, present: Set<MissingField>): List<Bson> =
        missing.map { Filters.eq("errors.message", it.validationMessage) } +
            present.map { Filters.ne("errors.message", it.validationMessage) }

    /**
     * The next [size] rows of the bulk-enrichment queue: the same filters and the same order (failure id, newest first)
     * as the erroneous list, so the queue is what the triage screens show. [afterFailureId] is the failure id returned by
     * the previous batch. Unlike the screens' cursor it is never looked up, so it stays valid after the row it names is
     * deleted (a fixed record loses its failure row).
     */
    suspend fun findEnrichmentBatch(
        missing: Set<MissingField>,
        present: Set<MissingField>,
        sourceFilter: BookSourceFilter,
        afterFailureId: String?,
        size: Int,
    ): EnrichmentBatch {
        val filters = missingFieldFilters(missing, present) +
            listOfNotNull(
                sourceFilter(sourceFilter),
                afterFailureId?.let { Filters.lt("_id", ObjectId(it)) },
            )
        val failures = bookFailureCollection
            .find(if (filters.isEmpty()) Filters.empty() else Filters.and(filters))
            .sort(Sorts.descending("_id"))
            .limit(size)
            .toList()
        val records = failures.mapNotNull { it.bookId }.takeIf { it.isNotEmpty() }
            ?.let { ids -> booksCollectionCollectionDb.find(Filters.`in`("brut.bookId", ids)).toList() }
            .orEmpty()
            .associateBy { it.brut.bookId }
        val candidates = failures.mapNotNull { failure ->
            val item = failure.bookId
                ?.let { records[it] }
                ?.let { mapBrutToErroneousBookItem(it.brut, failure) }
                ?: failure.takeIf { it.bookId == null }?.let(::failureToUrlErroneousBookItem)
            item?.let { EnrichmentCandidate(failure.id.toHexString(), it) }
        }
        return EnrichmentBatch(candidates, failures.lastOrNull()?.id?.toHexString())
    }

    /**
     * The records that come after [afterId] in the list (sorted by failure id, newest first). [afterId] is the id of a
     * listed record: its record id, or the id of a failure that has no record. `null` when it is not given or no longer
     * exists (a record that was just fixed is gone: the list then simply starts at the beginning).
     */
    private suspend fun cursorFilter(afterId: String?): Bson? {
        if (afterId.isNullOrBlank()) return null
        val objectId = runCatching { ObjectId(afterId) }.getOrNull()
        val failureFilter = if (objectId != null) {
            Filters.or(Filters.eq("_id", objectId), Filters.eq("bookId", afterId))
        } else {
            Filters.eq("bookId", afterId)
        }
        val failureId = bookFailureCollection.withDocumentClass<Document>()
            .find(failureFilter)
            .projection(Projections.include("_id"))
            .firstOrNull()
            ?.getObjectId("_id")
        return failureId?.let { Filters.lt("_id", it) }
    }

    private fun documentToErroneousBookSummaryItem(doc: Document): ErroneousBookSummaryItem? {
        val id = doc.getObjectId("_id")?.toHexString().orEmpty()
        val bookId = doc.getString("bookId")
        val url = doc.getString("url")
        val sourceStr = doc.getString("source") ?: SOURCE_SCRAP
        val errorsList = doc.getList("errors", Document::class.java)?.map { errDoc ->
            BookErrorDetail(
                type = errDoc.getString("type") ?: GENERIC_EXTERNAL_TYPE,
                message = errDoc.getString("message").orEmpty()
            )
        } ?: emptyList()

        return if (bookId != null) {
            createBookDocSummaryItem(bookId, doc, sourceStr, errorsList)
        } else if (url != null) {
            createUrlSummaryItem(id, url, sourceStr, errorsList)
        } else {
            null
        }
    }

    private fun createBookDocSummaryItem(
        bookId: String,
        doc: Document,
        sourceStr: String,
        errorsList: List<BookErrorDetail>
    ): ErroneousBookSummaryItem? {
        val brutDoc = doc.getList("bookDocs", Document::class.java)
            ?.firstOrNull()
            ?.get("brut", Document::class.java) ?: return null

        val title = brutDoc.getString("title").orEmpty()
        val cover = brutDoc.getString("cover").orEmpty()
        val category = brutDoc.getString("category").orEmpty()
        val detailUrl = brutDoc.getString("detailUrl").orEmpty()
        val isbn = brutDoc.getString("isbn")
        val authors = brutDoc.getList("authors", String::class.java) ?: emptyList()
        val publishedDate = brutDoc.getString("publishedDate")
        val pageCount = brutDoc.getInteger("pageCount")

        val hasParsingError = errorsList.any { it.type == PAGE_PARSING_ERROR_TYPE }
        val categoriesList = category.split(",").filter { it.isNotBlank() }

        return if (hasParsingError) {
            PageParsingErrorSummaryItem(
                id = bookId,
                source = sourceStr,
                title = title,
                cover = cover,
                categories = categoriesList,
                isbn = isbn,
                authors = authors,
                publishedDate = publishedDate,
                pageCount = pageCount,
                errors = errorsList,
                detailUrl = detailUrl
            )
        } else {
            ValidationFailedSummaryItem(
                id = bookId,
                source = sourceStr,
                title = title,
                cover = cover,
                categories = categoriesList,
                isbn = isbn,
                authors = authors,
                publishedDate = publishedDate,
                pageCount = pageCount,
                errors = errorsList,
                detailUrl = detailUrl
            )
        }
    }

    private fun createUrlSummaryItem(
        id: String,
        url: String,
        sourceStr: String,
        errorsList: List<BookErrorDetail>
    ): ErroneousBookSummaryItem {
        val hasParsingError = errorsList.any { it.type == PAGE_PARSING_ERROR_TYPE }
        return if (hasParsingError) {
            PageParsingErrorSummaryItem(
                id = id,
                source = sourceStr,
                detailUrl = url,
                errors = errorsList
            )
        } else {
            InfrastructureErrorSummaryItem(
                id = id,
                source = sourceStr,
                detailUrl = url,
                errors = errorsList
            )
        }
    }

    suspend fun getErroneousBookById(id: String): ErroneousBookItem? {
        val objectId = runCatching { ObjectId(id) }.getOrNull()
        val failureFilter = if (objectId != null) {
            Filters.or(Filters.eq("_id", objectId), Filters.eq("bookId", id))
        } else {
            Filters.eq("bookId", id)
        }
        val failure = bookFailureCollection.find(failureFilter).firstOrNull() ?: return null

        return if (failure.bookId == null) {
            failureToUrlErroneousBookItem(failure)
        } else {
            booksCollectionCollectionDb.find(Filters.eq("brut.bookId", failure.bookId))
                .firstOrNull()
                ?.let { bookToErroneousBookItem(it, failure) }
        }
    }

    private fun failureToUrlErroneousBookItem(failure: BookFailure): ErroneousBookItem {
        val hasParsingError = failure.errors.any { it.type == BookFailureType.PAGE_PARSING_ERROR }
        val url = failure.url.orEmpty()
        val errorDetails = failure.errors.map { BookErrorDetail(type = it.type.name, message = it.message) }
        return if (hasParsingError) {
            PageParsingErrorItem(
                id = failure.id.toHexString(),
                source = failure.source.name,
                detailUrl = url,
                errors = errorDetails
            )
        } else {
            InfrastructureErrorItem(
                id = failure.id.toHexString(),
                source = failure.source.name,
                detailUrl = url,
                errors = errorDetails
            )
        }
    }

    /**
     * Maps a stored [BookCollectionDb] and its [BookFailure] to a domain [ErroneousBookItem].
     */
    private fun bookToErroneousBookItem(book: BookCollectionDb, bookFailure: BookFailure): ErroneousBookItem {
        return mapBrutToErroneousBookItem(book.brut, bookFailure)
    }

    private fun mapBrutToErroneousBookItem(brut: BrutBook, bookFailure: BookFailure): ErroneousBookItem {
        val hasParsingError = bookFailure.errors.any { it.type == BookFailureType.PAGE_PARSING_ERROR }
        if (hasParsingError) {
            return PageParsingErrorItem(
                id = brut.bookId,
                source = bookFailure.source.name,
                title = brut.title,
                price = brut.price.parsePrice(),
                cover = brut.cover,
                categories = brut.category.split(",").filter { it.isNotBlank() },
                description = brut.description,
                isbn = brut.isbn,
                authors = brut.authors ?: emptyList(),
                publishedDate = brut.publishedDate,
                pageCount = brut.pageCount,
                language = brut.language,
                errors = bookFailure.errors.map { BookErrorDetail(type = it.type.name, message = it.message) },
                detailUrl = brut.detailUrl,
                downloadLinks = brut.downloadLinks,
            )
        }

        return ValidationFailedItem(
            id = brut.bookId,
            source = bookFailure.source.name,
            title = brut.title,
            price = brut.price.parsePrice(),
            cover = brut.cover,
            categories = brut.category.split(",").filter { it.isNotBlank() },
            description = brut.description,
            isbn = brut.isbn,
            authors = brut.authors ?: emptyList(),
            publishedDate = brut.publishedDate,
            pageCount = brut.pageCount,
            language = brut.language,
            errors = bookFailure.errors.map { BookErrorDetail(type = it.type.name, message = it.message) },
            detailUrl = brut.detailUrl,
            downloadLinks = brut.downloadLinks,
        )
    }

    private fun String.parsePrice(): Float? = filter { it.isDigit() || it == '.' }.toFloatOrNull()

    /**
     * Deletes all collected books.
     */
    suspend fun deleteAll() = booksCollectionCollectionDb.deleteMany(Filters.empty())

    /**
     * Upserts a list of [BookCollectionDb] items into the unified collection.
     *
     * A page scraped again updates its record: every field is refreshed except the first-seen date and the
     * collector, which are written only when the record is created.
     */
    private suspend fun insertCollectedBooks(books: List<BookCollectionDb>) {
        logger.debug("Upserting ${books.size} collected (mixed) books to unified collection")
        val bulkUpdates = books.map { book ->
            UpdateOneModel<BookCollectionDb>(
                Filters.and(Filters.eq("source", book.source), Filters.eq("brut.bookId", book.brut.bookId)),
                Updates.combine(upsertUpdates(book)),
                UpdateOptions().upsert(true)
            )
        }
        if (bulkUpdates.isNotEmpty()) {
            booksCollectionCollectionDb.bulkUpsertRetryingDuplicateKey(bulkUpdates)
        }
        logger.debug("Upserted ${books.size} collected (mixed) books to unified collection")
    }

    /**
     * A value of a new scrape replaces the stored one. An absent value (nothing, a blank text, an empty list or map)
     * never erases a stored one: a degraded scrape, such as a page parsed by the wrong scraper or a partial page the
     * source only half served, must not destroy what an earlier scrape found. `createdAt` and `collectedBy` describe the first
     * time the page was seen and are written only when the record is created.
     */
    private fun upsertUpdates(book: BookCollectionDb): List<Bson> {
        val brut = book.brut
        return listOfNotNull(
            Updates.setOnInsert("source", book.source),
            Updates.setOnInsert("brut.createdAt", brut.createdAt),
            brut.collectedBy?.let { Updates.setOnInsert("brut.collectedBy", it) },
            brutField("title", brut.title),
            brutField("bookId", brut.bookId),
            brutField("price", brut.price),
            brutField("cover", brut.cover),
            originalCoverUpdate(brut),
            brutField("category", brut.category),
            brutField("detailUrl", brut.detailUrl),
            brutField("description", brut.description),
            brutField("isbn", brut.isbn),
            brutField("authors", brut.authors),
            brutField("publishedDate", brut.publishedDate),
            brutField("pageCount", brut.pageCount),
            brutField("language", brut.language),
            brutField("downloadLinks", brut.downloadLinks),
            brutField("updatedAt", brut.updatedAt),
        )
    }

    /**
     * The update of one `brut` field. A present value is set. An absent text is only written when the record is
     * created (the stored model needs a text, empty at worst). Any other absent value is left out.
     */
    private fun brutField(name: String, value: Any?): Bson? = when {
        value.isPresent() -> Updates.set("brut.$name", value)
        value is String -> Updates.setOnInsert("brut.$name", value)
        else -> null
    }

    private fun Any?.isPresent(): Boolean = when (this) {
        null -> false
        is String -> isNotBlank()
        is Collection<*> -> isNotEmpty()
        is Map<*, *> -> isNotEmpty()
        else -> true
    }

    suspend fun saveCollectedBooks(books: List<CollectedBook>) {
        logger.debug("Upserting ${books.size} collected books to unified collection")
        insertCollectedBooks(books.map { collectedBookInfosToBookCollectionDb(it) })
    }
}


