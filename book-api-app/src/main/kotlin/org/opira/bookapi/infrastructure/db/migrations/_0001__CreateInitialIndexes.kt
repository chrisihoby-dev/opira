package org.opira.bookapi.infrastructure.db.migrations

import arrow.core.raise.catch
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.IndexModel
import com.mongodb.client.model.IndexOptions
import io.flamingock.api.annotations.Apply
import io.flamingock.api.annotations.Change
import io.flamingock.api.annotations.Rollback
import io.flamingock.api.annotations.TargetSystem
import org.bson.Document
import org.slf4j.LoggerFactory

private const val CHANGE_ID = "001-create-initial-indexes"
private const val CHANGE_AUTHOR = "opira"
private const val TARGET_SYSTEM_NAME = "mongodb-target"

private const val BOOKS_COLLECTION = "books"
private const val COLLECTED_BOOKS_COLLECTION = "collected-books"
private const val BOOK_FAILURES_COLLECTION = "book-failures"

private const val DEFAULT_INDEX_LANGUAGE = "none"
private const val INDEX_LANGUAGE_OVERRIDE = "none"
private const val ASCENDING_INDEX_ORDER = 1
private const val DESCENDING_INDEX_ORDER = -1
private const val TEXT_INDEX_TYPE = "text"

@Suppress("ClassNaming", "ClassName", "unused")
@Change(id = CHANGE_ID, author = CHANGE_AUTHOR, transactional = false)
@TargetSystem(id = TARGET_SYSTEM_NAME)
class _0001__CreateInitialIndexes {

    private val logger = LoggerFactory.getLogger(_0001__CreateInitialIndexes::class.java)

    @Apply
    @Suppress("unused")
    fun apply(database: MongoDatabase) {
        logger.info("Applying initial indexes migration...")

        val textIndexOptions = IndexOptions().apply {
            defaultLanguage(DEFAULT_INDEX_LANGUAGE)
            languageOverride(INDEX_LANGUAGE_OVERRIDE)
        }

        // 1. Books collection indexes
        val booksCollection = database.getCollection(BOOKS_COLLECTION)
        booksCollection.createIndexes(
            listOf(
                IndexModel(Document("isbn", ASCENDING_INDEX_ORDER), IndexOptions().unique(true)),
                IndexModel(Document("source", ASCENDING_INDEX_ORDER)),
                IndexModel(Document("createdAt", DESCENDING_INDEX_ORDER)),
                IndexModel(Document("title", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document(
                        mapOf(
                            "title" to TEXT_INDEX_TYPE,
                            "description" to TEXT_INDEX_TYPE,
                            "authors" to TEXT_INDEX_TYPE,
                            "isbn" to TEXT_INDEX_TYPE,
                            "categories" to TEXT_INDEX_TYPE
                        )
                    ),
                    textIndexOptions
                )
            )
        )

        // 2. Collected books collection indexes
        val collectedBooksCollection = database.getCollection(COLLECTED_BOOKS_COLLECTION)
        collectedBooksCollection.createIndexes(
            listOf(
                IndexModel(Document("brut.bookId", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document("source", ASCENDING_INDEX_ORDER)
                        .append("brut.bookId", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true)
                ),
                IndexModel(Document("brut.title", ASCENDING_INDEX_ORDER)),
                IndexModel(Document("brut.isbn", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document(
                        mapOf(
                            "brut.title" to TEXT_INDEX_TYPE,
                            "brut.description" to TEXT_INDEX_TYPE,
                            "brut.authors" to TEXT_INDEX_TYPE,
                            "brut.isbn" to TEXT_INDEX_TYPE
                        )
                    ),
                    textIndexOptions
                )
            )
        )

        // 3. Book failures collection indexes
        val bookFailuresCollection = database.getCollection(BOOK_FAILURES_COLLECTION)
        bookFailuresCollection.createIndexes(
            listOf(
                IndexModel(Document("bookId", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document("source", ASCENDING_INDEX_ORDER)
                        .append("_id", DESCENDING_INDEX_ORDER)
                ),
                IndexModel(
                    Document("source", ASCENDING_INDEX_ORDER)
                        .append("bookId", ASCENDING_INDEX_ORDER),
                    IndexOptions().unique(true).partialFilterExpression(Document("bookId", Document("\$type", "string")))
                ),
                IndexModel(Document("url", ASCENDING_INDEX_ORDER)),
                IndexModel(
                    Document(
                        mapOf(
                            "url" to TEXT_INDEX_TYPE,
                            "errors.message" to TEXT_INDEX_TYPE
                        )
                    ),
                    textIndexOptions
                )
            )
        )

        logger.info("Initial indexes migration applied successfully.")
    }

    @Rollback
    @Suppress("unused")
    fun rollback(database: MongoDatabase) {
        logger.info("Rolling back initial indexes migration...")
        catch({
            database.getCollection(BOOKS_COLLECTION).dropIndexes()
            database.getCollection(COLLECTED_BOOKS_COLLECTION).dropIndexes()
            database.getCollection(BOOK_FAILURES_COLLECTION).dropIndexes()
        }) { logger.warn("Rolling back the initial indexes failed.", it) }
    }
}
