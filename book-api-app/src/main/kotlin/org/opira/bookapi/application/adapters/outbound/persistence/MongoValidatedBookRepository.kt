package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.raise.catch
import com.mongodb.client.model.Filters
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.empty
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.gt
import com.mongodb.client.model.Filters.or
import com.mongodb.client.model.Projections
import com.mongodb.client.model.Sorts
import com.mongodb.client.model.UpdateOneModel
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates.combine
import com.mongodb.client.model.Updates.set
import com.mongodb.client.model.Updates.unset
import com.mongodb.client.model.Updates.setOnInsert
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.bson.conversions.Bson
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.entity.isValidHttpUrl
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.BookItem
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource.Api
import org.opira.book.domain.model.book.model.BookSource.Scrap
import org.opira.book.domain.model.book.model.BookSummaryItem
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.book.domain.model.book.model.SearchResultModel
import org.opira.book.domain.model.book.response.BooksOperationResponse
import org.opira.bookapi.application.adapters.outbound.persistence.model.Book
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSummaryDb
import org.slf4j.LoggerFactory
import java.time.Instant.ofEpochMilli
import kotlin.time.Clock.System.now

private const val INFRA_ERROR = "Infra error"
private const val SAVE_FAILED = "The books could not be saved. Try again later."

private val SUMMARY_PROJECTION: Bson = Projections.include(
    "_id", "title", "cover", "categories", "isbn", "authors", "publishedDate", "pageCount", "source", "downloadLinks",
    "language", "originalCover",
)

/** One page read from the database, before it is mapped to the domain result. */
private data class BookPage(
    val books: List<BookSummaryDb>,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
    val nextCursor: String?,
)

private val validatedBookLogger = LoggerFactory.getLogger(MongoValidatedBookRepository::class.java)

/**
 * Repository managing validated books in MongoDB.
 *
 * Responsibilities:
 * - Upsert batches of validated books into the `books` collection.
 * - Retrieve a single validated book by ID.
 * - Provide paginated text search across book fields, returning
 *   paginated [BookResult].
 */
class MongoValidatedBookRepository(database: MongoDatabase) {
    private val bookCollection: MongoCollection<Book> = database.getCollection<Book>("books")


    /**
     * Upserts a batch of validated [Book]s using bulk write operations.
     */
    suspend fun saveBooks(books: List<BookEntity>): BooksOperationResponse {
        validatedBookLogger.debug("Saving ${books.size} validated books to DB")
        val result: BooksOperationResponse = catch({
            bookCollection.bulkWrite(books.map(::bookEntityToUpdateModel))
            BooksOperationResponse.Success
        }) {
            validatedBookLogger.error("Saving {} validated books failed", books.size, it)
            BooksOperationResponse.Failure(SAVE_FAILED)
        }
        validatedBookLogger.debug("Saved ${books.size} validated books to DB")
        return result
    }

    /**
     * Returns the given ISBN spellings that are stored on a valid book. Best effort: when the database cannot answer,
     * the answer is empty (nothing is known to be resolved) and the error class is logged.
     */
    suspend fun findStoredIsbns(isbns: Set<String>): Set<String> {
        if (isbns.isEmpty()) return emptySet()
        return try {
            bookCollection.withDocumentClass<Document>()
                .find(Filters.`in`("isbn", isbns))
                .projection(Projections.include("isbn"))
                .toList()
                .mapNotNull { it.getString("isbn") }
                .toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            validatedBookLogger.warn("ISBN lookup failed for {} spellings: {}", isbns.size, e::class.simpleName)
            emptySet()
        }
    }

    /**
     * Builds an update model to upsert a single [Book] record using `isbn` as the key.
     *
     * The content fields are always replaced. The origin (source, page address, download links) is replaced only when
     * the saved book carries origin information, see [originUpdates].
     */
    fun bookEntityToUpdateModel(bookEntity: BookEntity): UpdateOneModel<Book> = UpdateOneModel<Book>(
        eq("isbn", bookEntity.isbn),
        combine(
            listOf(
                set("title", bookEntity.title),
                set("price", bookEntity.price),
                set("cover", bookEntity.coverImage),
                set("categories", bookEntity.categories),
                set("description", bookEntity.description),
                set("authors", bookEntity.authors),
                set("updatedAt", ofEpochMilli(now().toEpochMilliseconds())),
                set("publishedDate", bookEntity.publishedDate),
                set("pageCount", bookEntity.pageCount),
                set("language", bookEntity.language),
                set("previewLink", bookEntity.previewLink),
                setOnInsert("createdAt", ofEpochMilli(now().toEpochMilliseconds())),
            ) + originUpdates(bookEntity) + originalCoverUpdates(bookEntity) + provenanceUpdates(bookEntity)
        ),
        UpdateOptions().upsert(true)
    )

    /**
     * Where a book comes from: its source, its page address and its download links.
     *
     * A save that carries a page address or download links brings its origin and replaces the stored one. A save that
     * carries none (a registration without a stored record, such as the same fix sent a second time, once the first
     * one has removed the record) must not erase an origin that is already stored: it only sets the source when it
     * creates the book.
     */
    private fun originUpdates(bookEntity: BookEntity): List<Bson> {
        val source = when (bookEntity.source) {
            Scrap -> "SCRAP"
            Api -> "API"
        }
        val carriesOrigin = !bookEntity.detailUrl.isNullOrBlank() || !bookEntity.downloadLinks.isNullOrEmpty()
        return if (carriesOrigin) {
            listOf(
                set("source", source),
                set("detailUrl", bookEntity.detailUrl),
                set("downloadLinks", bookEntity.downloadLinks),
            )
        } else {
            listOf(setOnInsert("source", source))
        }
    }

    /**
     * The source's own cover link, kept next to a copied cover. A save that carries one writes it. A save whose cover
     * is the source's link again (copying switched off, or the copy failed) removes it: the cover is its own original
     * then. A save with a copied cover and no original (an admin's edit) keeps the stored one.
     */
    private fun originalCoverUpdates(bookEntity: BookEntity): List<Bson> = when {
        !bookEntity.originalCover.isNullOrBlank() -> listOf(set("originalCover", bookEntity.originalCover))
        bookEntity.coverImage.isValidHttpUrl() -> listOf(unset("originalCover"))
        else -> emptyList()
    }

    /**
     * Where the supplied values came from. A save always replaces the content fields, so it also replaces this: a book
     * saved without provenance (a person's edit, a new scrape) loses the old marks, because the text they described is
     * gone. Sources are stored apart from origins and never leave the server.
     */
    private fun provenanceUpdates(bookEntity: BookEntity): List<Bson> {
        val origins = bookEntity.provenance.entries.associate { (field, provenance) -> field.key to provenance.origin.name }
        val sources = bookEntity.provenance.entries
            .mapNotNull { (field, provenance) -> provenance.source?.let { field.key to it } }.toMap()
        return listOf(
            if (origins.isEmpty()) unset("fieldOrigins") else set("fieldOrigins", origins),
            if (sources.isEmpty()) unset("fieldSources") else set("fieldSources", sources),
        )
    }

    private fun Book.provenance(): Map<MissingField, FieldProvenance> = fieldOrigins.orEmpty().mapNotNull { (key, origin) ->
        val field = MissingField.fromKey(key)
        val kind = FieldOrigin.entries.firstOrNull { it.name == origin }
        if (field != null && kind != null) field to FieldProvenance(kind, fieldSources?.get(key)) else null
    }.toMap()

    /**
     * Maps a domain [BookEntity] to the persistence [Book] model.
     */
    fun bookEntityToBook(bookEntity: BookEntity): Book = Book(
        title = bookEntity.title,
        price = bookEntity.price,
        cover = bookEntity.coverImage,
        originalCover = bookEntity.originalCover,
        categories = bookEntity.categories,
        description = bookEntity.description,
        isbn = bookEntity.isbn,
        authors = bookEntity.authors,
        detailUrl = bookEntity.detailUrl,
        downloadLinks = bookEntity.downloadLinks,
        source = when (bookEntity.source) {
            Scrap -> "SCRAP"
            Api -> "API"
        },
        fieldOrigins = bookEntity.provenance.entries.associate { (field, provenance) -> field.key to provenance.origin.name }
            .takeIf { it.isNotEmpty() },
        fieldSources = bookEntity.provenance.entries.mapNotNull { (field, provenance) -> provenance.source?.let { field.key to it } }
            .toMap().takeIf { it.isNotEmpty() },
    )

    /**
     * Deletes all validated books.
     */
    suspend fun deleteAll() = bookCollection.deleteMany(empty())


    /**
     * Finds validated books matching [BookSearchQuery.searchTerm], [BookSearchQuery.sourceFilter] and
     * [BookSearchQuery.filters].
     *
     * With a search term, a book matches a MongoDB text-indexed field or an exact ISBN, and the results are sorted by
     * text score and paged by offset. Without one, the books are listed in id order, by offset or, with
     * [BookSearchQuery.afterId], after that book; [BookResult.nextCursor] then names where to continue.
     *
     * Infrastructure failures are logged and returned as a [GenericExternalError] without their cause: this search is public.
     */
    suspend fun findBooksBySearchTerm(
        query: BookSearchQuery
    ): SearchResultModel = catch({
        val filters = bookCollection.resolveFilters(query.filters)
        val conditions = listOfNotNull(searchTermFilter(query.searchTerm), sourceFilterOf(query.sourceFilter)) +
            filters.conditions()
        val filter = if (conditions.isEmpty()) empty() else and(conditions)

        val totalCount = bookCollection.countDocuments(filter)
        val totalPages = if (totalCount == 0L) 0 else ((totalCount + query.pageSize - 1) / query.pageSize).toInt()
        val page = if (query.searchTerm.isNotEmpty()) {
            rankedPage(filter, query, totalPages)
        } else {
            browsePage(filter, query)
        }

        BookResult(
            books = page.books.map(::bookSummaryDbToBookSummaryItem),
            currentPage = query.page,
            pageSize = query.pageSize,
            totalCount = totalCount,
            totalPages = totalPages,
            hasNext = page.hasNext,
            hasPrevious = page.hasPrevious,
            nextCursor = page.nextCursor,
        )
    }) {
        validatedBookLogger.error("Error searching books: ${it.message}", it)
        GenericExternalError(INFRA_ERROR)
    }

    /** The books of a text search, best match first, by offset. */
    private suspend fun rankedPage(filter: Bson, query: BookSearchQuery, totalPages: Int): BookPage {
        val textScore = Document("score", Document($$"$meta", "textScore"))
        val books = bookCollection.withDocumentClass<BookSummaryDb>().find(filter)
            .projection(Projections.fields(SUMMARY_PROJECTION, textScore))
            .sort(textScore)
            .skip(query.page * query.pageSize)
            .limit(query.pageSize)
            .toList()
        return BookPage(books, hasNext = query.page < totalPages - 1, hasPrevious = query.page > 0, nextCursor = null)
    }

    /**
     * The books of a listing, in id order: after [BookSearchQuery.afterId] when it names a book, otherwise by offset.
     * One book more than the page is read to know whether there is a next page.
     */
    private suspend fun browsePage(filter: Bson, query: BookSearchQuery): BookPage {
        val after = query.afterId?.let { catch({ ObjectId(it) }) { null } }
        val skip = if (after == null) query.page * query.pageSize else 0
        val read = bookCollection.withDocumentClass<BookSummaryDb>()
            .find(if (after == null) filter else and(filter, gt("_id", after)))
            .projection(SUMMARY_PROJECTION)
            .sort(Sorts.ascending("_id"))
            .skip(skip)
            .limit(query.pageSize + 1)
            .toList()
        val books = read.take(query.pageSize)
        val hasNext = read.size > query.pageSize
        return BookPage(
            books = books,
            hasNext = hasNext,
            hasPrevious = skip > 0 || after != null,
            nextCursor = books.lastOrNull()?.id?.toString()?.takeIf { hasNext },
        )
    }

    suspend fun findBookById(id: String): BookItem? {
        val objectId = catch({ ObjectId(id) }) { null }
        val filter = if (objectId != null) {
            or(eq("_id", objectId), eq("isbn", id))
        } else {
            eq("isbn", id)
        }
        val book = bookCollection.find(filter).firstOrNull() ?: return null
        return bookToBookItem(book)
    }

    private fun bookSummaryDbToBookSummaryItem(book: BookSummaryDb): BookSummaryItem {
        return BookSummaryItem(
            id = book.id.toString(),
            source = book.source,
            title = book.title,
            cover = book.cover,
            categories = book.categories,
            isbn = book.isbn,
            authors = book.authors,
            publishedDate = book.publishedDate,
            pageCount = book.pageCount,
            downloadLinks = book.downloadLinks,
            language = book.language,
            originalCover = book.originalCover,
        )
    }

    private fun bookToBookItem(book: Book): BookItem {
        return BookItem(
            id = book.id.toString(),
            source = book.source,
            title = book.title,
            price = book.price,
            cover = book.cover,
            categories = book.categories,
            description = book.description,
            isbn = book.isbn,
            authors = book.authors,
            createdAt = book.createdAt,
            updatedAt = book.updatedAt,
            publishedDate = book.publishedDate,
            pageCount = book.pageCount,
            language = book.language,
            downloadLinks = book.downloadLinks,
            detailUrl = book.detailUrl,
            previewLink = book.previewLink,
            provenance = book.provenance(),
            originalCover = book.originalCover,
        )
    }
}
