package org.opira.bookapi.maintenance.enrichment

import com.mongodb.client.model.Filters
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.client.model.Updates
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import java.util.Date
import kotlinx.coroutines.flow.firstOrNull
import org.bson.Document
import org.bson.conversions.Bson
import org.bson.types.ObjectId
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField

/**
 * The raw records, failure rows and valid books the job reads and changes, as plain documents: a snapshot is exactly
 * what was stored, whatever the model classes look like today.
 */
internal class EnrichmentRecords(database: MongoDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val collected = database.getCollection<Document>("collected-books")
    private val failures = database.getCollection<Document>("book-failures")
    private val books = database.getCollection<Document>("books")

    suspend fun snapshot(bookId: String, failureId: String): RecordSnapshot = RecordSnapshot(
        record = collected.find(Filters.eq("brut.bookId", bookId)).firstOrNull(),
        failure = failures.find(Filters.eq("_id", ObjectId(failureId))).firstOrNull(),
    )

    /** Writes the accepted values of [fields] onto the raw record. Other fields of the record are not touched. */
    suspend fun applyFields(bookId: String, book: FixedBook, fields: Set<MissingField>) {
        val updates = fields.mapNotNull { it.toUpdate(book) } + Updates.set("brut.updatedAt", Date(clock()))
        collected.updateOne(Filters.eq("brut.bookId", bookId), Updates.combine(updates))
    }

    private fun MissingField.toUpdate(book: FixedBook): Bson? = when (this) {
        MissingField.TITLE -> book.title?.let { Updates.set("brut.title", it) }
        MissingField.COVER -> book.cover?.let { Updates.set("brut.cover", it) }
        MissingField.DESCRIPTION -> book.description?.let { Updates.set("brut.description", it) }
        MissingField.ISBN -> book.isbn?.let { Updates.set("brut.isbn", it) }
        MissingField.AUTHORS -> book.authors.takeIf { it.isNotEmpty() }?.let { Updates.set("brut.authors", it) }
    }

    /** Puts the record and the failure row back as they were. A part that did not exist before is left alone. */
    suspend fun restore(snapshot: RecordSnapshot) {
        snapshot.record?.let { collected.replaceOne(Filters.eq("_id", it["_id"]), it, ReplaceOptions().upsert(true)) }
        snapshot.failure?.let { failures.replaceOne(Filters.eq("_id", it["_id"]), it, ReplaceOptions().upsert(true)) }
    }

    /**
     * Removes the valid book with [isbn] only when it was created at or after [since]: a book that existed before the
     * run is never removed. Returns whether a book was removed.
     */
    suspend fun deleteBookCreatedSince(isbn: String, since: Date): Boolean =
        books.deleteOne(Filters.and(Filters.eq("isbn", isbn), Filters.gte("createdAt", since))).deletedCount > 0
}
