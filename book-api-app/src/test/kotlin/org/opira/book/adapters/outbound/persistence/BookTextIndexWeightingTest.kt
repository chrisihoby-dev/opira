package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.MongoClients
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.bson.Document
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.infrastructure.db.migrations._0006__WeightBookTextIndex
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val BIG_PAGE = 50
private const val ORIGINAL_INDEX = "title_text_description_text_authors_text_isbn_text_categories_text"
private const val WEIGHTED_INDEX = "books_text_weighted"

/** A book whose only mention of the searched word `zebra` is in the one field given. */
private fun bookWith(isbn: String, title: String, description: String, categories: List<String>, authors: List<String>) =
    BookEntity(
        isbn = isbn,
        title = title,
        coverImage = "http://example.com/$isbn.jpg",
        description = description,
        categories = categories,
        authors = authors,
        id = isbn,
        publishedDate = null,
        language = "en",
        source = BookSource.Scrap,
    )

class BookTextIndexWeightingTest : BehaviorSpec() {
    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(mongoDBContainer))

        val connectionString = "mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(MONGO_PORT)}"
        val databaseName = "test-db-weighting"
        val mongoClient = createMongoClient(connectionString)
        val database = createMongoDatabase(connectionString, databaseName)
        val repository = MongoValidatedBookRepository(database)
        val syncClient = MongoClients.create(connectionString)
        val books = syncClient.getDatabase(databaseName).getCollection("books")

        // Saved in the reverse of the order they must be found in: an index that weights nothing keeps the saved order.
        val inDescription = bookWith("2000000001", "Plain One", "zebra", listOf("Other"), listOf("Someone"))
        val inCategory = bookWith("2000000002", "Plain Two", "other", listOf("zebra"), listOf("Someone"))
        val inAuthor = bookWith("2000000003", "Plain Three", "other", listOf("Other"), listOf("zebra"))
        val inTitle = bookWith("2000000004", "zebra", "other", listOf("Other"), listOf("Someone"))

        fun textIndexes() = books.listIndexes().toList().filter { it.get("key", Document::class.java).containsKey("_fts") }

        suspend fun titlesOf(term: String): List<String?> = (
            repository.findBooksBySearchTerm(BookSearchQuery(term, page = 0, pageSize = BIG_PAGE)) as BookResult
            ).books.map { it.title }

        beforeSpec {
            repository.deleteAll()
            repository.saveBooks(listOf(inDescription, inCategory, inAuthor, inTitle))
        }

        afterSpec {
            syncClient.close()
            mongoClient.close()
        }

        Given("a database where every migration ran") {
            When("the books text index is read") {
                Then("it is the only text index, and it weights the title above the rest") {
                    val indexes = textIndexes()
                    indexes.map { it.getString("name") } shouldBe listOf(WEIGHTED_INDEX)
                    val index = indexes.single()
                    index.get("weights", Document::class.java) shouldBe Document("authors", 5)
                        .append("categories", 2)
                        .append("description", 1)
                        .append("isbn", 1)
                        .append("title", 10)
                    index.getString("default_language") shouldBe "none"
                    index.getString("language_override") shouldBe "none"
                }
            }

            When("a word is searched") {
                Then("a book that has it in the title comes before the authors, the categories and the description") {
                    titlesOf("zebra") shouldContainExactly listOf("zebra", "Plain Three", "Plain Two", "Plain One")
                }

                Then("which books match does not depend on the weights") {
                    titlesOf("zebra") shouldContainExactlyInAnyOrder listOf("zebra", "Plain Three", "Plain Two", "Plain One")
                    titlesOf("other") shouldContainExactlyInAnyOrder listOf("zebra", "Plain One", "Plain Two", "Plain Three")
                }
            }
        }

        Given("the migration rolled back") {
            val migration = _0006__WeightBookTextIndex()
            val syncDatabase = syncClient.getDatabase(databaseName)

            When("it is undone") {
                migration.rollback(syncDatabase)

                Then("the original index is back, with every field weighted the same") {
                    val indexes = textIndexes()
                    indexes.map { it.getString("name") } shouldBe listOf(ORIGINAL_INDEX)
                    indexes.single().get("weights", Document::class.java)!!.values.toSet() shouldBe setOf(1)
                }

                Then("the search still finds the same books") {
                    titlesOf("zebra") shouldContainExactlyInAnyOrder listOf("zebra", "Plain Three", "Plain Two", "Plain One")
                }
            }

            When("it is applied again, and once more") {
                migration.apply(syncDatabase)
                migration.apply(syncDatabase)

                Then("there is one text index again, the weighted one, and the order is back") {
                    textIndexes().map { it.getString("name") } shouldBe listOf(WEIGHTED_INDEX)
                    titlesOf("zebra") shouldContainExactly listOf("zebra", "Plain Three", "Plain Two", "Plain One")
                }
            }
        }
    }
}
