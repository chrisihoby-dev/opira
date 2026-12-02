package org.opira.bookapi.infrastructure.db.migrations

import com.mongodb.client.MongoCollection
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexModel
import com.mongodb.client.model.IndexOptions
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "006-weight-book-text-index"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val BOOKS_COLLECTION = "books"
private const val TEXT_INDEX_TYPE = "text"
private const val TEXT_INDEX_KEY = "_fts"
private const val NO_LANGUAGE = "none"

/** The name migration 001 gave the books text index (MongoDB builds it from the fields). */
private const val ORIGINAL_TEXT_INDEX = "title_text_description_text_authors_text_isbn_text_categories_text"
private const val WEIGHTED_TEXT_INDEX = "books_text_weighted"

private const val TITLE_WEIGHT = 10
private const val AUTHORS_WEIGHT = 5
private const val CATEGORIES_WEIGHT = 2
private const val DESCRIPTION_WEIGHT = 1
private const val ISBN_WEIGHT = 1

/** The fields of the books text index, in the order migration 001 declared them. */
private val textFields = listOf("title", "description", "authors", "isbn", "categories")

/**
 * A word in the title counts more than the same word in the description, so a search for `dracula` ranks the book
 * called *Dracula* above a report that mentions it. Weights of 10 (title), 5 (authors), 2 (categories) and 1 (description,
 * isbn) were chosen on a copy of the 48,201 local books.
 *
 * A collection holds one text index and the weights of an index cannot be changed, so the index is replaced. Which books
 * match does not change, only their score. The change runs at start, before the server answers, so no search meets the
 * gap between the two indexes. Building the index takes about nine seconds for 48,000 books.
 */
@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0006__WeightBookTextIndex {

    private val logger = LoggerFactory.getLogger(_0006__WeightBookTextIndex::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying the weighted books text index migration...")
        database.getCollection(BOOKS_COLLECTION).replaceTextIndex(
            name = WEIGHTED_TEXT_INDEX,
            weights = Document("title", TITLE_WEIGHT)
                .append("authors", AUTHORS_WEIGHT)
                .append("categories", CATEGORIES_WEIGHT)
                .append("description", DESCRIPTION_WEIGHT)
                .append("isbn", ISBN_WEIGHT),
        )
        logger.info("Weighted books text index migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back the weighted books text index migration...")
        database.getCollection(BOOKS_COLLECTION).replaceTextIndex(name = ORIGINAL_TEXT_INDEX, weights = null)
    }
}

/**
 * Replaces the text index of the collection. Any existing text index is dropped, found by its key, not by its name, so
 * this works whatever it was called and does nothing special when there is none.
 */
private fun MongoCollection<Document>.replaceTextIndex(name: String, weights: Document?) {
    listIndexes()
        .filter { it.get("key", Document::class.java).containsKey(TEXT_INDEX_KEY) }
        .map { it.getString("name") }
        .toList()
        .forEach(::dropIndex)
    val options = IndexOptions().name(name).defaultLanguage(NO_LANGUAGE).languageOverride(NO_LANGUAGE)
    weights?.let(options::weights)
    createIndexes(listOf(IndexModel(Document(textFields.associateWith { TEXT_INDEX_TYPE }), options)))
}
