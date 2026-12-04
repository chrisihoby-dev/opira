package org.opira.book.adapters.outbound.persistence

import com.mongodb.MongoWriteException
import com.mongodb.client.MongoClients
import com.mongodb.client.MongoDatabase
import com.mongodb.client.model.Filters
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.bson.Document
import org.opira.bookapi.infrastructure.db.migrations.BOOKS_ORIGINAL_COVER_INDEX
import org.opira.bookapi.infrastructure.db.migrations.COLLECTED_ORIGINAL_COVER_INDEX
import org.opira.bookapi.infrastructure.db.migrations.COVER_BACKFILL_LOG_INDEX
import org.opira.bookapi.infrastructure.db.migrations._0007__CreateCoverCopyIndexes
import org.opira.bookapi.infrastructure.db.migrations._0008__CreateCoverBackfillLogIndex
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val LINK = "https://www.gutenberg.org/cache/epub/1/pg1.cover.medium.jpg"

private fun MongoDatabase.indexNames(collection: String): List<String> =
    getCollection(collection).listIndexes().map { it.getString("name") }.toList()

/** The plan MongoDB would use for the lookup of copies by original cover, as JSON. */
private fun MongoDatabase.lookupPlan(collection: String, field: String): String =
    getCollection(collection).find(Filters.`in`(field, listOf(LINK))).explain().toJson()

class CoverCopyIndexesTest : BehaviorSpec() {
    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(container))
        val client = MongoClients.create("mongodb://${container.host}:${container.getMappedPort(MONGO_PORT)}")
        val database = client.getDatabase("cover-copy-indexes")
        val migration = _0007__CreateCoverCopyIndexes()

        beforeSpec {
            database.getCollection("books").insertOne(Document("isbn", "1").append("cover", "/x").append("originalCover", LINK))
            database.getCollection("collected-books")
                .insertOne(Document("brut", Document("bookId", "1").append("cover", "/x").append("originalCover", LINK)))
        }

        Given("the cover copy migration") {
            When("it is applied, twice") {
                migration.apply(database)
                migration.apply(database)

                Then("both collections have their index, and the lookups of copies use it") {
                    database.indexNames("books") shouldContain BOOKS_ORIGINAL_COVER_INDEX
                    database.indexNames("collected-books") shouldContain COLLECTED_ORIGINAL_COVER_INDEX
                    database.lookupPlan("books", "originalCover") shouldContain BOOKS_ORIGINAL_COVER_INDEX
                    database.lookupPlan("collected-books", "brut.originalCover") shouldContain COLLECTED_ORIGINAL_COVER_INDEX
                }
            }

            When("it is rolled back, twice") {
                migration.rollback(database)
                migration.rollback(database)

                Then("both indexes are gone, and nothing else") {
                    database.indexNames("books") shouldNotContain BOOKS_ORIGINAL_COVER_INDEX
                    database.indexNames("collected-books") shouldNotContain COLLECTED_ORIGINAL_COVER_INDEX
                    database.indexNames("books") shouldBe listOf("_id_")
                }
            }
        }

        Given("the cover backfill log migration") {
            val logMigration = _0008__CreateCoverBackfillLogIndex()
            val log = database.getCollection("cover-copy-log")

            When("it is applied, twice") {
                logMigration.apply(database)
                logMigration.apply(database)

                Then("a run and a book have one entry at most") {
                    database.indexNames("cover-copy-log") shouldContain COVER_BACKFILL_LOG_INDEX
                    log.insertOne(Document("runId", "r").append("bookId", "b"))
                    shouldThrow<MongoWriteException> { log.insertOne(Document("runId", "r").append("bookId", "b")) }
                }
            }

            When("it is rolled back, twice") {
                logMigration.rollback(database)
                logMigration.rollback(database)

                Then("the index is gone") {
                    database.indexNames("cover-copy-log") shouldBe listOf("_id_")
                }
            }
        }

        afterSpec { client.close() }
    }
}
