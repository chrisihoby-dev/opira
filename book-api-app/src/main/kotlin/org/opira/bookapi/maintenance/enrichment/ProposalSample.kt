package org.opira.bookapi.maintenance.enrichment

import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random
import org.bson.Document
import org.bson.json.JsonMode
import org.bson.json.JsonWriterSettings
import org.opira.book.domain.model.book.model.BookToFix
import org.opira.book.domain.model.book.model.FixedBook
import org.opira.book.domain.model.book.model.MissingField

private val PRETTY_JSON = JsonWriterSettings.builder().indent(true).outputMode(JsonMode.RELAXED).build()

/**
 * A uniform random sample of the proposals a run made, for the owner to read before trusting the rest (reservoir
 * sampling: every proposal has the same chance, whatever the run's length). The file holds book text on purpose, since
 * it is the review artifact; it is written outside the source tree and never logged.
 */
internal class ProposalSample(private val size: Int, private val random: Random) {
    private val kept = ArrayList<Document>(size)
    private var seen = 0

    fun offer(build: () -> Document) {
        seen++
        if (kept.size < size) {
            kept += build()
        } else {
            val slot = random.nextInt(seen)
            if (slot < size) kept[slot] = build()
        }
    }

    /** Writes the sample as JSON and returns its path, or `null` when there was nothing to review. */
    fun writeTo(directory: Path, name: String): Path? {
        if (kept.isEmpty()) return null
        Files.createDirectories(directory)
        val path = directory.resolve("$name.json")
        Files.writeString(path, Document("proposals", kept).toJson(PRETTY_JSON))
        return path
    }
}

/** One proposal for the review file: for each field the job would write, what is stored now and what would replace it. */
internal fun proposalDocument(before: BookToFix, change: Change): Document = Document("bookId", before.id)
    .append("title", before.title)
    .append("outcome", if (change.complete) "COMPLETE" else "PARTIAL")
    .append(
        "fields",
        change.filled.map { (field, provenance) ->
            Document("field", field.key)
                .append("before", before.valueOf(field))
                .append("after", change.book.valueOf(field))
                .append("source", provenance.source)
        },
    )

private fun BookToFix.valueOf(field: MissingField): String? = when (field) {
    MissingField.TITLE -> title
    MissingField.COVER -> cover
    MissingField.DESCRIPTION -> description
    MissingField.ISBN -> isbn
    MissingField.AUTHORS -> authors.joinToString(", ").ifEmpty { null }
}

private fun FixedBook.valueOf(field: MissingField): String? = when (field) {
    MissingField.TITLE -> title
    MissingField.COVER -> cover
    MissingField.DESCRIPTION -> description
    MissingField.ISBN -> isbn
    MissingField.AUTHORS -> authors.joinToString(", ").ifEmpty { null }
}
