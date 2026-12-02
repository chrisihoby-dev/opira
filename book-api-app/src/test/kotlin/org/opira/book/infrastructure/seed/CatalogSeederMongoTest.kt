package org.opira.book.infrastructure.seed

import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Updates.set
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.application.ports.inbound.book.BooksValidationStorageUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.book.ValidBookIsbnLookup
import org.opira.book.application.usecase.book.saveAndValidateBooks
import org.opira.book.application.usecase.book.validateBooks
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCatalogSeedMarker
import org.opira.bookapi.application.adapters.outbound.persistence.MongoResolvedRecordsPurger
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.infrastructure.seed.CatalogSeedOutcome
import org.opira.bookapi.infrastructure.seed.IsCatalogSeeded
import org.opira.bookapi.infrastructure.seed.MarkCatalogSeeded
import org.opira.bookapi.infrastructure.seed.SeedBook
import org.opira.bookapi.infrastructure.seed.SeedCatalog
import org.opira.bookapi.infrastructure.seed.loadSeedCatalog
import org.opira.bookapi.infrastructure.seed.seedCatalog
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val PRIDE_AND_PREJUDICE = "1342"

/** The seed against a real MongoDB, through the real validated save path (no fake of the database). */
class CatalogSeederMongoTest : BehaviorSpec() {

    init {
        val mongoContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
        install(TestContainerProjectExtension(mongoContainer))
        val connectionString = "mongodb://${mongoContainer.host}:${mongoContainer.getMappedPort(27017)}"

        val bundled = loadSeedCatalog()

        /** A database of its own per scenario, with the real save path and the real marker. */
        class Scenario(name: String) {
            private val database = createMongoDatabase(connectionString, name)
            private val validatedRepository = MongoValidatedBookRepository(database)
            private val purger = MongoResolvedRecordsPurger(database)
            private val marker = MongoCatalogSeedMarker(database)

            val books = database.getCollection<Document>("books")
            val failures = database.getCollection<Document>("book-failures")
            val collected = database.getCollection<Document>("collected-books")
            val state = database.getCollection<Document>("seed-state")

            private val saveBooks = BooksValidationStorageUseCase { infos, authorsRequired, errorsSaver ->
                saveAndValidateBooks(
                    validateBooks = BooksValidationUseCase { list, required -> validateBooks(list, required) },
                    bookEntitiesSaver = BookEntitiesSaver(validatedRepository::saveBooks),
                    purgeResolvedRecords = ResolvedRecordsPurger(purger::purge),
                    validBookIsbns = ValidBookIsbnLookup(validatedRepository::findStoredIsbns),
                    bookInfos = infos,
                    authorsRequired = authorsRequired,
                    bookErrorsSaver = errorsSaver,
                )
            }

            suspend fun seed(catalog: SeedCatalog = bundled): CatalogSeedOutcome = seedCatalog(
                catalog = catalog,
                isSeeded = IsCatalogSeeded(marker::isApplied),
                markSeeded = MarkCatalogSeeded(marker::markApplied),
                saveBooks = saveBooks,
            )

            suspend fun seeded(): Boolean = marker.isApplied()
        }

        fun validBook(id: Int, title: String = "Title $id") = SeedBook(
            gutenbergId = id,
            title = title,
            authors = listOf("Author $id"),
            description = "Description $id",
            descriptionSource = "Project Gutenberg (automatically generated summary)",
            categories = listOf("Novels"),
            language = "en",
            cover = "https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg",
            downloadLinks = mapOf("EPUB" to "https://www.gutenberg.org/ebooks/$id.epub3.images"),
        )

        Given("an empty database") {
            val scenario = Scenario("seed-first-start")

            When("the bundled catalogue is seeded") {
                val outcome = scenario.seed()

                Then("every book is stored, once, and the marker is written") {
                    outcome shouldBe CatalogSeedOutcome.Seeded(bundled.books.size)
                    scenario.books.countDocuments() shouldBe bundled.books.size.toLong()
                    scenario.seeded() shouldBe true
                    scenario.state.countDocuments() shouldBe 1L
                }

                Then("a stored book keeps its authors, categories, download links and the AI mark of its summary") {
                    val stored = checkNotNull(scenario.books.find(eq("isbn", PRIDE_AND_PREJUDICE)).toList().singleOrNull()) {
                        "The bundled catalogue is expected to hold $PRIDE_AND_PREJUDICE"
                    }
                    stored.getList("authors", String::class.java) shouldBe listOf("Jane Austen")
                    stored.getList("categories", String::class.java).isNotEmpty() shouldBe true
                    stored.get("downloadLinks", Document::class.java).keys.first() shouldBeIn listOf("EPUB", "Kindle", "HTML", "Plain text")
                    stored.get("fieldOrigins", Document::class.java).getString("description") shouldBe "AI"
                    stored.get("fieldSources", Document::class.java).getString("description") shouldBe
                        "Project Gutenberg (automatically generated summary)"
                }

                Then("nothing lands in the triage: no failure row and no raw record") {
                    scenario.failures.countDocuments() shouldBe 0L
                    scenario.collected.countDocuments() shouldBe 0L
                }
            }
        }

        Given("a database that was seeded and whose admin then edited a book") {
            val scenario = Scenario("seed-restart")
            scenario.seed()
            scenario.books.updateOne(eq("isbn", PRIDE_AND_PREJUDICE), set("title", "Edited by an admin"))

            When("the application starts again") {
                val outcome = scenario.seed()

                Then("the seed does nothing: the edit is kept and no book is added") {
                    outcome shouldBe CatalogSeedOutcome.AlreadySeeded
                    scenario.books.find(eq("isbn", PRIDE_AND_PREJUDICE)).toList().single().getString("title") shouldBe "Edited by an admin"
                    scenario.books.countDocuments() shouldBe bundled.books.size.toLong()
                }
            }
        }

        Given("a catalogue with one valid book and one without a title") {
            val scenario = Scenario("seed-refused")
            val catalog = SeedCatalog("a test", listOf(validBook(1), validBook(2, title = "")))

            When("it is seeded") {
                val outcome = scenario.seed(catalog)

                Then("it fails and the marker stays unwritten, so the next start tries again") {
                    outcome.shouldBeInstanceOf<CatalogSeedOutcome.Failed>()
                    scenario.seeded() shouldBe false
                }

                Then("the refused book is not sent to the triage: a bad bundled file is a defect, not data to review") {
                    scenario.failures.countDocuments() shouldBe 0L
                }
            }

            When("it is seeded again after the file was fixed") {
                val outcome = scenario.seed(SeedCatalog("a test", listOf(validBook(1), validBook(2))))

                Then("the books are saved once each (the first book was saved by the first attempt) and the marker is written") {
                    outcome shouldBe CatalogSeedOutcome.Seeded(2)
                    scenario.books.countDocuments() shouldBe 2L
                    scenario.seeded() shouldBe true
                }
            }
        }

        Given("two instances starting at the same time on an empty database") {
            val scenario = Scenario("seed-two-instances")

            When("both seed") {
                val outcomes = coroutineScope { listOf(async { scenario.seed() }, async { scenario.seed() }).awaitAll() }

                Then("no book is stored twice, and neither instance fails") {
                    outcomes.none { it is CatalogSeedOutcome.Failed } shouldBe true
                    scenario.books.countDocuments() shouldBe bundled.books.size.toLong()
                    scenario.state.countDocuments() shouldBe 1L
                }
            }
        }
    }
}
