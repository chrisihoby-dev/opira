package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.model.Filters.eq
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.flow.first
import org.bson.Document
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCoverCopyFinder
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.FieldOrigin
import org.opira.book.domain.model.book.model.FieldProvenance
import org.opira.book.domain.model.book.model.MissingField
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class MongoValidatedBookRepositoryTest : BehaviorSpec() {

    init {
        // Set up MongoDB container
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        // Get MongoDB connection string
        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        // Set up MongoDB client and repository
        val mongoClient = createMongoClient(mongoConnectionString)
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "test-db-v2")
        val repository = MongoValidatedBookRepository(mongoDatabase)

        // Test data
        val book1 = BookEntity(
            source = BookSource.Scrap,
            isbn = "1234567890",
            title = "Test Book 1",
            coverImage = "http://example.com/cover1.jpg",
            description = "A test book description",
            categories = listOf("Fiction", "Adventure"),
            price = 10.99f,
            id = "1",
            authors = listOf("An unknown author")
        )

        val book2 = BookEntity(
            source = BookSource.Scrap,
            isbn = "0987654321",
            title = "Test Book 2",
            coverImage = "http://example.com/cover2.jpg",
            description = "Another test book description",
            categories = listOf("Non-Fiction", "Science"),
            price = 15.99f,
            id = "2",
            authors = listOf("An unknown author")
        )

        val book3 = BookEntity(
            source = BookSource.Scrap,
            isbn = "5432167890",
            title = "Test Book 3",
            coverImage = "http://example.com/cover3.jpg",
            description = "Yet another test book description",
            categories = listOf("Fiction", "Mystery"),
            price = 20.99f,
            id = "3",
            authors = listOf("An unknown author")
        )

        val book4Api = BookEntity(
            source = BookSource.Api,
            isbn = "9999999999",
            title = "API Test Book",
            coverImage = "http://example.com/cover4.jpg",
            description = "An API book description",
            categories = listOf("Technology"),
            price = 25.99f,
            id = "4",
            authors = listOf("API Author"),
            previewLink = "http://example.com/preview4"
        )

        val allBooks = listOf(book1, book2, book3, book4Api)
        val fictionBooks = listOf(book1, book3)

        afterSpec {
            // Close the MongoDB client after all tests
            mongoClient.close()
        }

        Given("a MongoDB repository") {

            When("saveBooks is called with a list of books") {
                Then("all books should be saved") {
                    // Save multiple books
                    repository.saveBooks(allBooks)

                    // Verify each book was saved correctly
                    for (book in allBooks) {
                        val savedBook = repository.bookEntityToBook(book)

                        savedBook.isbn shouldBe book.isbn
                        savedBook.title shouldBe book.title
                        savedBook.cover shouldBe book.coverImage
                        savedBook.description shouldBe book.description
                        savedBook.categories shouldBe book.categories
                        savedBook.price shouldBe book.price
                        savedBook.authors shouldBe book.authors
                    }
                }
            }
        }

        Given("a MongoDB repository with existing books") {
            beforeTest {
                // Save some initial books
                repository.saveBooks(fictionBooks)
            }

            When("saveBooks is called with new books") {
                Then("the new books should be added") {
                    // Save a new book
                    repository.saveBooks(listOf(book2))

                    // Verify all books are now saved
                    for (book in allBooks) {
                        val savedBook = repository.bookEntityToBook(book)

                        savedBook.isbn shouldBe book.isbn
                        savedBook.title shouldBe book.title
                        savedBook.cover shouldBe book.coverImage
                        savedBook.description shouldBe book.description
                        savedBook.categories shouldBe book.categories
                        savedBook.price shouldBe book.price
                        savedBook.authors shouldBe book.authors
                    }
                }
            }

            When("saveBooks is called with updated books") {
                Then("the books should be updated") {
                    // Create an updated version of an existing book
                    val updatedBook = book1.copy(
                        title = "Updated Test Book 1",
                        price = 11.99f
                    )

                    // Save the updated book
                    repository.saveBooks(listOf(updatedBook))

                    // Verify the book was updated
                    val savedBook = repository.bookEntityToBook(updatedBook)

                    savedBook.isbn shouldBe updatedBook.isbn
                    savedBook.title shouldBe "Updated Test Book 1"
                    savedBook.price shouldBe 11.99f
                    savedBook.cover shouldBe updatedBook.coverImage
                    savedBook.description shouldBe updatedBook.description
                    savedBook.categories shouldBe updatedBook.categories
                    savedBook.authors shouldBe updatedBook.authors
                }
            }
        }

        Given("a MongoDB repository for conversion methods") {

            When("bookEntityToBook is called") {
                Then("it should convert BookEntity to Book correctly") {
                    val book = repository.bookEntityToBook(book1)

                    book.isbn shouldBe book1.isbn
                    book.title shouldBe book1.title
                    book.cover shouldBe book1.coverImage
                    book.description shouldBe book1.description
                    book.categories shouldBe book1.categories
                    book.price shouldBe book1.price
                    book.authors shouldBe book1.authors
                }
            }
        }
        Given("a MongoDB repository with mixed source books") {
            beforeTest {
                repository.deleteAll()
                repository.saveBooks(allBooks)
            }

            When("findBooksBySearchTerm is called with All filter") {
                Then("it should return books from both sources") {
                    val query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    val result = repository.findBooksBySearchTerm(query) as BookResult
                    result.books.size shouldBe 4
                    result.books.any { it.title == "API Test Book" } shouldBe true
                    result.books.any { it.title == "Test Book 1" } shouldBe true
                }
            }

            When("findBooksBySearchTerm is called with ScrapedOnly filter") {
                Then("it should only return SCRAP books") {
                    val query = BookSearchQuery("", 0, 10, BookSourceFilter.ScrapedOnly)
                    val result = repository.findBooksBySearchTerm(query) as BookResult
                    result.books.size shouldBe 3
                    result.books.all { it.title != "API Test Book" } shouldBe true
                }
            }

            When("findBooksBySearchTerm is called with ApiOnly filter") {
                Then("it should only return API books") {
                    val query = BookSearchQuery("", 0, 10, BookSourceFilter.ApiOnly)
                    val result = repository.findBooksBySearchTerm(query) as BookResult
                    result.books.size shouldBe 1
                    result.books.first().title shouldBe "API Test Book"
                }
            }

            When("findBooksBySearchTerm is called with text search and ApiOnly filter") {
                Then("it should apply both filters") {
                    val query = BookSearchQuery("API Test Book", 0, 10, BookSourceFilter.ApiOnly)
                    val result = repository.findBooksBySearchTerm(query) as BookResult
                    result.books.size shouldBe 1
                    result.books.first().title shouldBe "API Test Book"

                    val queryEmpty = BookSearchQuery("NonExistent", 0, 10, BookSourceFilter.ApiOnly)
                    val resultEmpty = repository.findBooksBySearchTerm(queryEmpty) as BookResult
                    println("resultEmpty books: ${resultEmpty.books}")
                    resultEmpty.books.size shouldBe 0
                }
            }
        }

        Given("a book whose origin (source, page address, download links) is stored") {
            val scraped = BookEntity(
                source = BookSource.Scrap,
                isbn = "9780306406157",
                title = "Scraped title",
                coverImage = "http://example.com/origin.jpg",
                description = "A description",
                categories = listOf("Fiction"),
                price = 10f,
                id = "origin-1",
                authors = listOf("An Author"),
                detailUrl = "https://shop.example/p/1",
                downloadLinks = mapOf("EPUB3" to "https://shop.example/1.epub"),
            )

            When("the same ISBN is saved again without any origin information") {
                Then("the content is refreshed and the stored origin stays") {
                    repository.saveBooks(listOf(scraped))
                    repository.saveBooks(
                        listOf(scraped.copy(source = BookSource.Api, title = "Edited title", detailUrl = null, downloadLinks = null))
                    )

                    val stored = repository.findBookById("9780306406157")!!
                    stored.title shouldBe "Edited title"
                    stored.source shouldBe "SCRAP"
                    stored.detailUrl shouldBe "https://shop.example/p/1"
                    stored.downloadLinks shouldBe mapOf("EPUB3" to "https://shop.example/1.epub")
                }
            }

            When("the same ISBN is saved again with another origin") {
                Then("the new origin replaces the stored one, as before") {
                    val fromApi = scraped.copy(
                        source = BookSource.Api,
                        isbn = "9780134757599",
                        id = "origin-2",
                        detailUrl = "https://catalog.example/volumes/2",
                        downloadLinks = null,
                    )
                    repository.saveBooks(listOf(fromApi))
                    repository.saveBooks(
                        listOf(fromApi.copy(source = BookSource.Scrap, detailUrl = "https://shop.example/p/2", downloadLinks = scraped.downloadLinks))
                    )

                    val stored = repository.findBookById("9780134757599")!!
                    stored.source shouldBe "SCRAP"
                    stored.detailUrl shouldBe "https://shop.example/p/2"
                    stored.downloadLinks shouldBe scraped.downloadLinks
                }
            }

            When("a book is saved with the origin of a model-written description") {
                val marked = scraped.copy(
                    source = BookSource.Api, isbn = "9780596517748", id = "prov-1", detailUrl = null, downloadLinks = null,
                    provenance = mapOf(
                        MissingField.DESCRIPTION to FieldProvenance(FieldOrigin.AI, "AI (acme/model)"),
                        MissingField.COVER to FieldProvenance(FieldOrigin.LOOKUP, "Opira catalog (b1)"),
                    ),
                )
                repository.saveBooks(listOf(marked))

                Then("it is stored and read back with the origin and the source of each marked field") {
                    repository.findBookById("9780596517748")!!.provenance shouldBe marked.provenance
                }

                Then("the same book saved again by a person, with no marks, loses them: the text they described is gone") {
                    repository.saveBooks(listOf(marked.copy(provenance = emptyMap(), description = "Rewritten by a person.")))

                    repository.findBookById("9780596517748")!!.provenance shouldBe emptyMap()
                }
            }

            When("a new book is saved without any origin information") {
                Then("it is created with its source and no page address") {
                    repository.saveBooks(
                        listOf(scraped.copy(source = BookSource.Api, isbn = "9781593279509", id = "origin-3", detailUrl = null, downloadLinks = null))
                    )

                    val stored = repository.findBookById("9781593279509")!!
                    stored.source shouldBe "API"
                    stored.detailUrl shouldBe null
                    stored.downloadLinks shouldBe null
                }
            }
        }

        Given("a book whose cover is a copy on the stack's storage") {
            val link = "https://www.gutenberg.org/cache/epub/1/pg1.cover.medium.jpg"
            val copy = "/storage/v1/object/public/images/books-cover/${"c".repeat(64)}.jpg"
            val copied = BookEntity(
                source = BookSource.Scrap,
                isbn = "9780140449136",
                title = "Copied cover",
                coverImage = copy,
                originalCover = link,
                description = "A description",
                price = 1f,
                id = "copy-1",
                authors = listOf("An Author"),
            )
            val books = mongoDatabase.getCollection<Document>("books")
            suspend fun storedCovers(): Pair<String?, String?> =
                books.find(eq("isbn", copied.isbn)).first().let { it.getString("cover") to it.getString("originalCover") }

            When("it is saved") {
                Then("the copy and the source's link are stored, and the link finds the copy") {
                    repository.saveBooks(listOf(copied))

                    storedCovers() shouldBe (copy to link)
                    MongoCoverCopyFinder(mongoDatabase).find(setOf(link, "https://covers.openlibrary.org/b/id/1-L.jpg")) shouldBe
                        mapOf(link to copy)
                }
            }

            When("it is read back, in a listing, a text search and alone") {
                Then("each answer carries the copy and the source's link, for the clients' fallback") {
                    repository.saveBooks(listOf(copied))

                    listOf(BookSearchQuery("", 0, 50, BookSourceFilter.All), BookSearchQuery("Copied cover", 0, 10))
                        .forEach { query ->
                            val listed = repository.findBooksBySearchTerm(query).shouldBeInstanceOf<BookResult>()
                                .books.single { it.isbn == copied.isbn }
                            (listed.cover to listed.originalCover) shouldBe (copy to link)
                        }
                    val alone = repository.findBookById(copied.isbn).shouldNotBeNull()
                    (alone.cover to alone.originalCover) shouldBe (copy to link)
                }
            }

            When("it is saved again by an admin's edit, which sends the copy without the original") {
                Then("the stored original stays") {
                    repository.saveBooks(listOf(copied))
                    repository.saveBooks(listOf(copied.copy(title = "Edited", originalCover = null)))

                    storedCovers() shouldBe (copy to link)
                }
            }

            When("it is saved again with the source's link as its cover (copying switched off, or the copy failed)") {
                Then("the original is removed, and the link no longer finds a copy") {
                    repository.saveBooks(listOf(copied))
                    repository.saveBooks(listOf(copied.copy(coverImage = link, originalCover = null)))

                    storedCovers() shouldBe (link to null)
                    MongoCoverCopyFinder(mongoDatabase).find(setOf(link)) shouldBe emptyMap()
                }
            }
        }
    }
}
