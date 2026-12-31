package org.opira.book.adapters.outbound.persistence

import arrow.core.NonEmptyList
import com.mongodb.client.model.Filters
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.application.ports.inbound.book.BookRegistrationUseCase
import org.opira.book.application.ports.inbound.book.BooksValidationUseCase
import org.opira.book.application.ports.outbound.book.BookEntitiesSaver
import org.opira.book.application.ports.outbound.book.ResolvedRecordsPurger
import org.opira.book.application.ports.outbound.errorFixer.ErroneousBookDetailsFetcher
import org.opira.book.application.usecase.book.registerBook
import org.opira.book.application.usecase.book.validateBooks
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.inbound.book.service.BooksRegistrationService
import org.opira.bookapi.application.adapters.inbound.book.service.VALIDATION_ERROR
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoResolvedRecordsPurger
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.common.dtos.BookInfosRequest
import org.opira.common.dtos.BookResponse
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ISBN_13 = "9780306406157"
private const val OTHER_ISBN_13 = "9780134757599"

class ResolvedRecordsIntegrationTest : BehaviorSpec() {

    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
        install(TestContainerProjectExtension(mongoDBContainer))

        val connectionString = "mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(27017)}"
        val database = createMongoDatabase(connectionString, "resolution-test-db")
        val collectedRepository = MongoCollectedBookRepository(database)
        val failureRepository = MongoBookFailureRepository(database)
        val validatedRepository = MongoValidatedBookRepository(database)
        val purger = MongoResolvedRecordsPurger(database)

        val collectedDocs = database.getCollection<Document>("collected-books")
        val failureDocs = database.getCollection<Document>("book-failures")
        val bookDocs = database.getCollection<Document>("books")

        // A database whose client is already closed: every operation on it raises.
        val unreachable = createMongoClient(connectionString).let { client ->
            client.getDatabase("unreachable").also { client.close() }
        }

        fun scraped(id: String, isbn: String = ISBN_13) = CollectedBook(
            BookInfo.ScrapedBookInfo(
                id = id,
                isbn = isbn,
                title = "Title $id",
                cover = "https://example.com/$id.jpg",
                description = "Description $id",
                category = "Fiction",
                price = "10.00",
                authors = listOf("Author"),
                detailUrl = "https://shop.example/p/$id",
                downloadLinks = mapOf("EPUB3" to "https://shop.example/$id.epub"),
            )
        )

        fun fromApi(id: String, isbn: String = ISBN_13) = CollectedBook(
            BookInfo.ApiBookInfo(
                id = id,
                isbn = isbn,
                title = "Title $id",
                cover = "https://example.com/$id.jpg",
                description = "Description $id",
                category = "Fiction",
                price = "10.00",
                authors = listOf("Author"),
                detailUrl = "https://catalog.example/volumes/$id",
            )
        )

        suspend fun failureFor(id: String, source: BookSource = BookSource.SCRAP) =
            failureRepository.saveFailures(
                listOf(BookProcessFailure(id, NonEmptyList(DefaultBookError("Missing title"), emptyList()))),
                source,
            )

        /** Every document of the three collections a registration can touch. */
        suspend fun everythingStored(): List<List<Document>> =
            listOf(collectedDocs, failureDocs, bookDocs).map { it.find().toList() }

        val registration = BooksRegistrationService(
            bookRegistrationUseCase = BookRegistrationUseCase { bookInfo ->
                registerBook(
                    validateBooks = BooksValidationUseCase { books, required -> validateBooks(books, required) },
                    bookEntitiesSaver = BookEntitiesSaver(validatedRepository::saveBooks),
                    purgeResolvedRecords = ResolvedRecordsPurger(purger::purge),
                    bookInfo = bookInfo,
                )
            },
            erroneousBookDetailsFetcher = ErroneousBookDetailsFetcher(collectedRepository::getErroneousBookById),
        )

        fun fixRequest(id: String, isbn: String, title: String = "Fixed $id") = BookInfosRequest(
            id = id,
            title = title,
            cover = "https://example.com/$id.jpg",
            categories = listOf("Fiction"),
            description = "A description",
            isbn = isbn,
            authors = listOf("Author"),
            pageCount = 100,
            publishedYear = 2020,
            previewLink = "https://example.com/preview",
            price = 10f,
            publishedDate = "2020-01-01",
            language = "en",
        )

        beforeEach {
            collectedDocs.deleteMany(Filters.empty())
            failureDocs.deleteMany(Filters.empty())
            bookDocs.deleteMany(Filters.empty())
        }

        Given("raw records and failure rows for three books") {
            When("two of them are purged") {
                Then("only the third book keeps its raw record, and url-based failures are untouched") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("a"), scraped("b"), scraped("c")))
                    failureFor("a")
                    failureFor("b")
                    failureFor("c")
                    failureDocs.insertOne(Document("url", "https://example.com/blocked").append("errors", emptyList<Document>()))

                    purger.purge(listOf("a", "b"))

                    collectedDocs.find().toList().map { (it["brut"] as Document).getString("bookId") } shouldBe listOf("c")
                    failureDocs.find().toList().map { it.getString("bookId") }
                        .shouldContainExactlyInAnyOrder("c", null)
                }
            }

            When("the same purge runs again, or runs with no ids") {
                Then("nothing fails and nothing else is removed") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("a"), scraped("c")))
                    purger.purge(listOf("a"))
                    purger.purge(listOf("a"))
                    purger.purge(emptyList())

                    collectedDocs.countDocuments() shouldBe 1
                }
            }

            When("the database cannot be reached") {
                Then("the purge does not raise") {
                    MongoResolvedRecordsPurger(unreachable).purge(listOf("a", "b"))
                }
            }
        }

        Given("valid books stored by ISBN") {
            When("asking which ISBN spellings are stored") {
                Then("only the stored ones come back, and an empty question has an empty answer") {
                    registration.registerBook(fixRequest("stored", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()

                    validatedRepository.findStoredIsbns(setOf(ISBN_13, OTHER_ISBN_13, "nope")) shouldBe setOf(ISBN_13)
                    validatedRepository.findStoredIsbns(emptySet()).shouldBeEmpty()
                }
            }

            When("the database cannot be reached") {
                Then("the answer is empty, not an error") {
                    MongoValidatedBookRepository(unreachable).findStoredIsbns(setOf(ISBN_13)).shouldBeEmpty()
                }
            }
        }

        Given("a collected book with a failure row, fixed by an admin") {
            When("the fixed book is registered and saved") {
                Then("the book is in books and its failure row and raw record are gone") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("fix-1", isbn = "")))
                    failureFor("fix-1")
                    collectedRepository.saveCollectedBooks(listOf(scraped("other")))
                    failureFor("other")

                    val response = registration.registerBook(fixRequest("fix-1", ISBN_13))

                    response.shouldBeInstanceOf<BookResponse.Success>()
                    bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().size shouldBe 1
                    collectedDocs.find().toList().map { (it["brut"] as Document).getString("bookId") } shouldBe listOf("other")
                    failureDocs.find().toList().map { it.getString("bookId") } shouldBe listOf("other")
                }
            }

            When("the fix is refused") {
                Then("the scraped book keeps its one failure row, with the source and the errors it had") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("keep", isbn = OTHER_ISBN_13)))
                    failureFor("keep")
                    val before = everythingStored()

                    val response = registration.registerBook(fixRequest("keep", OTHER_ISBN_13, title = ""))

                    response shouldBe BookResponse.Failure(VALIDATION_ERROR, listOf("Title should be provided"))
                    everythingStored() shouldBe before
                }
            }

            When("the fix of an API book is refused") {
                Then("its failure row still describes the stored book, not what the admin typed") {
                    collectedRepository.saveCollectedBooks(listOf(fromApi("api-keep", isbn = "")))
                    failureFor("api-keep", BookSource.API)
                    val before = everythingStored()

                    val response = registration.registerBook(fixRequest("api-keep", OTHER_ISBN_13, title = ""))

                    response.shouldBeInstanceOf<BookResponse.Failure>()
                    everythingStored() shouldBe before
                }
            }

            When("the fix is refused and the ISBN typed in it belongs to another valid book") {
                Then("the record and its failure row are kept: a typing mistake never deletes a book") {
                    registration.registerBook(fixRequest("good", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()
                    collectedRepository.saveCollectedBooks(listOf(scraped("mistyped", isbn = "")))
                    failureFor("mistyped")
                    val before = everythingStored()

                    val response = registration.registerBook(fixRequest("mistyped", ISBN_13, title = ""))

                    response.shouldBeInstanceOf<BookResponse.Failure>()
                    everythingStored() shouldBe before
                }
            }

            When("a book nobody collected is refused") {
                Then("it leaves no failure row, which would name no book") {
                    val response = registration.registerBook(fixRequest("typed-by-hand", ISBN_13, title = ""))

                    response.shouldBeInstanceOf<BookResponse.Failure>()
                    failureDocs.countDocuments() shouldBe 0
                }
            }
        }

        Given("a collected book fixed by an admin") {
            When("the stored record is a scraped book") {
                Then("the fixed book is saved as scraped, with the page and download links of the record") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("origin-1", isbn = "")))
                    failureFor("origin-1")

                    registration.registerBook(fixRequest("origin-1", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()

                    val saved = bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().single()
                    saved.getString("source") shouldBe "SCRAP"
                    saved.getString("detailUrl") shouldBe "https://shop.example/p/origin-1"
                    (saved["downloadLinks"] as Document).getString("EPUB3") shouldBe "https://shop.example/origin-1.epub"
                }
            }

            When("the stored record is an API book") {
                Then("the fixed book stays an API book and keeps the page of the record") {
                    collectedRepository.saveCollectedBooks(listOf(fromApi("origin-2", isbn = "")))
                    failureFor("origin-2", BookSource.API)

                    registration.registerBook(fixRequest("origin-2", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()

                    val saved = bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().single()
                    saved.getString("source") shouldBe "API"
                    saved.getString("detailUrl") shouldBe "https://catalog.example/volumes/origin-2"
                }
            }

            When("the same fix is registered a second time, after the first one removed the record") {
                Then("the book keeps the scraped origin of the first save and takes the new content") {
                    collectedRepository.saveCollectedBooks(listOf(scraped("origin-4", isbn = "")))
                    failureFor("origin-4")

                    registration.registerBook(fixRequest("origin-4", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()
                    registration.registerBook(fixRequest("origin-4", ISBN_13, title = "Fixed again"))
                        .shouldBeInstanceOf<BookResponse.Success>()

                    val saved = bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().single()
                    saved.getString("title") shouldBe "Fixed again"
                    saved.getString("source") shouldBe "SCRAP"
                    saved.getString("detailUrl") shouldBe "https://shop.example/p/origin-4"
                    (saved["downloadLinks"] as Document).getString("EPUB3") shouldBe "https://shop.example/origin-4.epub"
                }
            }

            When("the stored record has relative download links (an older parser) and is fixed") {
                Then("the fix goes through and the book is saved with absolute links") {
                    collectedRepository.saveCollectedBooks(
                        listOf(
                            CollectedBook(
                                BookInfo.ScrapedBookInfo(
                                    id = "origin-5",
                                    title = "Title origin-5",
                                    cover = "https://example.com/origin-5.jpg",
                                    category = "Fiction",
                                    detailUrl = "https://www.gutenberg.org/ebooks/8310",
                                    description = "Description",
                                    downloadLinks = mapOf("EPUB3" to "/ebooks/8310.epub3.images"),
                                )
                            )
                        )
                    )
                    failureFor("origin-5")

                    registration.registerBook(fixRequest("origin-5", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()

                    val saved = bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().single()
                    saved.getString("source") shouldBe "SCRAP"
                    (saved["downloadLinks"] as Document).getString("EPUB3") shouldBe
                        "https://www.gutenberg.org/ebooks/8310.epub3.images"
                    collectedDocs.countDocuments() shouldBe 0
                    failureDocs.countDocuments() shouldBe 0
                }
            }

            When("there is no stored record for the id (a manual add)") {
                Then("the book is saved as an API book without a page") {
                    registration.registerBook(fixRequest("origin-3", ISBN_13)).shouldBeInstanceOf<BookResponse.Success>()

                    val saved = bookDocs.find(Filters.eq("isbn", ISBN_13)).toList().single()
                    saved.getString("source") shouldBe "API"
                    saved.getString("detailUrl").shouldBeNull()
                }
            }
        }
    }
}
