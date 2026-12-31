package org.opira.bookapi.application.adapters.outbound.persistence

import arrow.core.NonEmptyList
import arrow.core.toNonEmptyListOrNull
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.UpdateOneModel
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoCollection
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import org.bson.Document
import org.opira.book.domain.model.book.model.BaseBookDomainError
import org.opira.book.domain.model.book.model.DefaultDomainBaseBookError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.EncounteredExternalError
import org.opira.book.domain.model.book.model.AccessRefusedError
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.model.SourceUnavailableError
import org.opira.book.domain.model.book.model.GenericExternalError
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType.ACCESS_REFUSED
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType.PAGE_PARSING_ERROR
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType.SOURCE_UNAVAILABLE
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType.GENERIC_EXTERNAL
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailure
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureDetail
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource.API
import org.slf4j.LoggerFactory

// referred by SaveBookErrorsFn
class MongoBookFailureRepository(database: MongoDatabase) {
    private val logger = LoggerFactory.getLogger(MongoBookFailureRepository::class.java)
    private val bookFailureCollection: MongoCollection<BookFailure> =
        database.getCollection<BookFailure>("book-failures")

    suspend fun saveFailure(failure: BookProcessFailure, source: BookSource = API) {
        logger.debug("Saving book failure for bookId: ${failure.bookId}")
        bookFailureCollection.insertOne(bookProcessFailureToBookFailure(failure, source))
        logger.debug("Saved book failure for bookId: ${failure.bookId}")
    }

    suspend fun saveFailures(failures: List<BookProcessFailure>, source: BookSource = API) {
        logger.debug("Saving ${failures.size} book failures to DB")
        val failuresUpsert = failures.map { bookProcessFailureToBookFailure(it, source) }
            .map { bookFailure ->
                UpdateOneModel<BookFailure>(
                    // The filter names every field of the unique (source, bookId) index, so when two workers upsert
                    // the same row at once MongoDB retries the losing insert itself instead of failing it.
                    and(eq("source", bookFailure.source), eq("bookId", bookFailure.bookId)),
                    Updates.combine(
                        Updates.setOnInsert("bookId", bookFailure.bookId),
                        Updates.setOnInsert("source", bookFailure.source),
                        Updates.setOnInsert("createdAt", bookFailure.createdAt),
                        Updates.set("errors", bookFailure.errors),
                    ),
                    UpdateOptions().upsert(true)
                )
            }
        bookFailureCollection.bulkUpsertRetryingDuplicateKey(failuresUpsert)
        logger.debug("Saved ${failures.size} book failures to DB")
    }

    /**
     * Deletes all recorded failures from the collection.
     */
    suspend fun deleteAll() = bookFailureCollection.deleteMany(Document())


    private fun bookProcessFailureToBookFailure(failure: BookProcessFailure, source: BookSource): BookFailure =
        BookFailure(
            bookId = failure.bookId,
            errors = failure.errors.map { BookFailureDetail(BookFailureType.VALIDATION, it.message) },
            source = source,
        )

    // SaveBookErrorsFn reference
    suspend fun saveBookErrors(source: BookSource, baseBookDomainErrors: NonEmptyList<BaseBookDomainError>) {
        saveBookErrorsInternal(baseBookDomainErrors, source)
    }

    /**
     * Replaces the errors of the failure row each book already has. It never adds a row, so a book fixed by an admin in the
     * meantime does not come back to the triage, and the row keeps its source. An error that names no book has no row here.
     */
    suspend fun rewriteBookErrors(baseBookDomainErrors: NonEmptyList<BaseBookDomainError>) {
        val rewrites = baseBookDomainErrors.filterIsInstance<DomainBaseBookErrorWithId>().groupBy { it.id }
            .map { (bookId, errors) ->
                UpdateOneModel<BookFailure>(
                    eq("bookId", bookId),
                    Updates.set("errors", errors.map { BookFailureDetail(BookFailureType.VALIDATION, it.message) }),
                )
            }
        if (rewrites.isNotEmpty()) bookFailureCollection.bulkWrite(rewrites)
    }

    private suspend fun saveBookErrorsInternal(
        baseBookDomainErrors: NonEmptyList<BaseBookDomainError>,
        source: BookSource,
    ) {
        logger.debug("Processing ${baseBookDomainErrors.size} book errors from ${source.name}")

        // Partition validation errors from external errors
        val validationErrors = baseBookDomainErrors.filterIsInstance<DomainBaseBookErrorWithId>()
        val externalErrors = baseBookDomainErrors.filterNot { it is DomainBaseBookErrorWithId }

        if (validationErrors.isNotEmpty()) {
            // groupBy never yields an empty group, so mapNotNull drops nothing; it only avoids a `!!`.
            val failures = validationErrors.groupBy { it.id }.mapNotNull { (id, errors) ->
                errors.toNonEmptyListOrNull()?.let { grouped ->
                    BookProcessFailure(id, grouped.map { DefaultBookError(it.message) })
                }
            }
            logger.debug("Saving ${failures.size} domain validation errors")
            saveFailures(failures, source)
        }

        if (externalErrors.isNotEmpty()) {
            val externalBookFailures = mutableListOf<BookFailure>()
            externalErrors.forEach { error ->
                when (error) {
                    is DefaultDomainBaseBookError -> {
                        logger.warn("Default domain error encountered: ${error.message}")
                        externalBookFailures.add(
                            BookFailure(
                                errors = listOf(BookFailureDetail(GENERIC_EXTERNAL, error.message)),
                                source = source
                            )
                        )
                    }
                    is AccessRefusedError -> {
                        logger.warn("Access refused by the source: ${error.message}")
                        externalBookFailures.add(
                            BookFailure(
                                url = error.url,
                                errors = listOf(BookFailureDetail(ACCESS_REFUSED, error.message)),
                                source = source
                            )
                        )
                    }
                    is PageParsingError -> {
                        logger.error("Parsing error encountered at ${error.pageUrl}: ${error.message}")
                        externalBookFailures.add(
                            BookFailure(
                                url = error.pageUrl,
                                errors = listOf(BookFailureDetail(PAGE_PARSING_ERROR, error.message)),
                                source = source
                            )
                        )
                    }
                    is SourceUnavailableError -> {
                        logger.error("Source unavailable: ${error.message}")
                        externalBookFailures.add(
                            BookFailure(
                                url = error.url,
                                errors = listOf(BookFailureDetail(SOURCE_UNAVAILABLE, error.message)),
                                source = source
                            )
                        )
                    }
                    is GenericExternalError -> {
                        logger.error("Generic external error: ${error.message}")
                        externalBookFailures.add(
                            BookFailure(
                                url = error.url,
                                errors = listOf(BookFailureDetail(GENERIC_EXTERNAL, error.message)),
                                source = source
                            )
                        )
                    }
                    is EncounteredExternalError -> {
                        logger.error("Fallback external error: ${error.message}, cause: ${error.cause}")
                        externalBookFailures.add(
                            BookFailure(
                                url = error.url,
                                errors = listOf(BookFailureDetail(GENERIC_EXTERNAL, error.message)),
                                source = source
                            )
                        )
                    }
                    else -> {
                        logger.error("Unknown domain error encountered: $error")
                        externalBookFailures.add(
                            BookFailure(
                                errors = listOf(BookFailureDetail(GENERIC_EXTERNAL, error.toString())),
                                source = source
                            )
                        )
                    }
                }
            }
            if (externalBookFailures.isNotEmpty()) {
                bookFailureCollection.insertMany(externalBookFailures)
                logger.debug("Saved ${externalBookFailures.size} external errors to DB")
            }
        }
    }
}
