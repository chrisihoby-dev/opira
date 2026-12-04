package org.opira.book.adapters.outbound.persistence

import arrow.core.NonEmptyList
import com.mongodb.MongoBulkWriteException
import com.mongodb.MongoException
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.UpdateOneModel
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCoverCopyFinder
import org.opira.bookapi.application.adapters.outbound.persistence.bulkUpsertRetryingDuplicateKey
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.model.MissingField
import org.opira.book.domain.model.book.model.ValidationMessages
import org.opira.book.domain.model.book.model.BookErrorDetail
import org.opira.book.domain.model.book.model.InfrastructureErrorSummaryItem
import org.opira.book.domain.model.book.model.ValidationFailedSummaryItem
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookCollectionDb
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailure
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureDetail
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class MongoCollectedBookRepositoryTest : BehaviorSpec() {

    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        val mongoClient = createMongoClient(mongoConnectionString)
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "test-db")
        val repository = MongoCollectedBookRepository(mongoDatabase)
        val booksCollection = mongoDatabase.getCollection<BookCollectionDb>("collected-books")

        fun sampleCollectedBook(
            id: String,
            title: String = "Title $id",
            price: String = "12.50",
            source: BookSource = BookSource.SCRAP,
            description: String? = "Description $id",
            collectedBy: String? = null,
        ) = CollectedBook(
            if (source == BookSource.SCRAP) {
                BookInfo.ScrapedBookInfo(
                id = id,
                title = title,
                price = price,
                cover = "http://cover/$id",
                category = "Cat1,Cat2",
                detailUrl = "http://detail/$id",
                description = description,
                isbn = "ISBN-$id",
                language = "fr",
                authors = listOf("Author1", "Author2"),
                publishedDate = "2020-01-01",
                pageCount = 200,
                collectedBy = collectedBy,
            )
            } else {
                BookInfo.ApiBookInfo(
                id = id,
                title = title,
                price = price,
                cover = "http://cover/$id",
                category = "Cat1,Cat2",
                detailUrl = "http://detail/$id",
                description = description,
                isbn = "ISBN-$id",
                language = "fr",
                authors = listOf("Author1", "Author2"),
                publishedDate = "2020-01-01",
                pageCount = 200,
                collectedBy = collectedBy,
            )
            }
        )

        val failuresCollection = mongoDatabase.getCollection<BookFailure>("book-failures")

        // Other specs sharing the database may drop these collections together with their indexes.
        suspend fun ensureUniqueIndexes() {
            booksCollection.createIndex(Indexes.ascending("source", "brut.bookId"), IndexOptions().unique(true))
            failuresCollection.createIndex(
                Indexes.ascending("source", "bookId"),
                IndexOptions().unique(true).partialFilterExpression(Document("bookId", Document("\$type", "string"))),
            )
        }

        beforeEach {
            booksCollection.deleteMany(Filters.empty())
            failuresCollection.deleteMany(Filters.empty())
        }

        afterSpec {
            mongoClient.close()
        }

        Given("insertCollectedBooksToBrutBooks") {
            When("inserting a single collected book with SCRAP source") {
                Then("it should be stored with correct source and brut fields") {
                    val book = sampleCollectedBook("b-1", title = "My Book", price = "15.00")
                    repository.saveCollectedBooks(listOf(book))

                    val saved = booksCollection.find().toList()
                    saved shouldHaveSize 1
                    val cb = saved.first()
                    cb.source shouldBe BookSource.SCRAP
                    cb.brut.bookId shouldBe "b-1"
                    cb.brut.title shouldBe "My Book"
                    cb.brut.price shouldBe "15.00"
                }
            }

            When("inserting multiple collected books") {
                Then("all should be inserted") {
                    val books = listOf(
                        sampleCollectedBook("b-1"),
                        sampleCollectedBook("b-2"),
                        sampleCollectedBook("b-3"),
                    )
                    repository.saveCollectedBooks(books)

                    val saved = booksCollection.find().toList()
                    saved shouldHaveSize 3
                    saved.map { it.brut.bookId } shouldContainAll listOf("b-1", "b-2", "b-3")
                    saved.map { it.source }.toSet() shouldBe setOf(BookSource.SCRAP)
                }
            }

            When("inserting with API source") {
                Then("the source should be API") {
                    val book = sampleCollectedBook("a-1", source = BookSource.API)
                    repository.saveCollectedBooks(listOf(book))

                    val saved = booksCollection.find().toList()
                    saved shouldHaveSize 1
                    saved.first().source shouldBe BookSource.API
                }
            }
        }

        Given("findErroneousBooks with no failures") {
            When("there are no failures at all") {
                Then("it should return an empty ErroneousBookResult") {
                    repository.saveCollectedBooks(
                        listOf(sampleCollectedBook("b-1"))
                    )

                    val result = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    )

                    result shouldBe ErroneousBookResult(
                        currentPage = 0,
                        pageSize = 10,
                        totalCount = 0,
                        totalPages = 0,
                        hasNext = false,
                        hasPrevious = false,
                        erroneousBooks = emptyList(),
                    )
                }
            }
        }

        Given("findErroneousBooks with matching failures") {
            When("failures match existing brut books") {
                Then("it should return erroneous books with mapped errors") {
                    val books = listOf(
                        sampleCollectedBook("b-1", title = "Book One", price = "15.00"),
                        sampleCollectedBook("b-2", title = "Book Two", price = "20.00"),
                    )
                    repository.saveCollectedBooks(books)

                    val failures = listOf(
                        BookFailure(
                            bookId = "b-1",
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "Missing ISBN"))
                        ),
                        BookFailure(
                            bookId = "b-2",
                                errors = listOf(
                                BookFailureDetail(BookFailureType.VALIDATION, "Invalid price"),
                                BookFailureDetail(BookFailureType.VALIDATION, "Missing cover")
                            )
                        ),
                    )
                    failuresCollection.insertMany(failures)

                    val result = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    )

                    (result is ErroneousBookResult) shouldBe true
                    val errResult = result as ErroneousBookResult
                    errResult.totalCount shouldBe 2
                    errResult.totalPages shouldBe 1
                    errResult.erroneousBooks shouldHaveSize 2
                    errResult.erroneousBooks.map { it.id } shouldContainAll listOf("b-1", "b-2")

                    val item1 =
                        errResult.erroneousBooks.first { it.id == "b-1" } as ValidationFailedSummaryItem
                    item1.title shouldBe "Book One"
                    item1.errors shouldBe listOf(
                        BookErrorDetail(
                            "VALIDATION",
                            "Missing ISBN"
                        )
                    )

                    val item2 =
                        errResult.erroneousBooks.first { it.id == "b-2" } as ValidationFailedSummaryItem
                    item2.errors shouldBe listOf(
                        BookErrorDetail("VALIDATION", "Invalid price"),
                        BookErrorDetail("VALIDATION", "Missing cover")
                    )
                }
            }

            When("failures reference non-existing books") {
                Then("those ids should be ignored in the result") {
                    repository.saveCollectedBooks(
                        listOf(sampleCollectedBook("b-1")),
                    )

                    val failures = listOf(
                        BookFailure(
                            bookId = "b-1",
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "E1"))
                        ),
                        BookFailure(
                            bookId = "missing-id",
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "E2"))
                        ),
                    )
                    failuresCollection.insertMany(failures)

                    val result = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    )

                    (result is ErroneousBookResult) shouldBe true
                    val errResult = result as ErroneousBookResult
                    errResult.totalCount shouldBe 2
                    errResult.erroneousBooks.map { it.id } shouldBe listOf("b-1")
                }
            }
        }

        Given("findErroneousBooks with pagination") {
            When("there are more erroneous books than pageSize") {
                Then("it should paginate correctly") {
                    val ids = (1..7).map { "p-$it" }
                    val books = ids.map { sampleCollectedBook(it) }
                    repository.saveCollectedBooks(books)

                    val failures = ids.map {
                        BookFailure(
                            bookId = it,
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "E-$it"))
                        )
                    }
                    failuresCollection.insertMany(failures)

                    val page0 = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 3, BookSourceFilter.All)
                    ) as ErroneousBookResult

                    page0.totalCount shouldBe 7
                    page0.totalPages shouldBe 3
                    page0.erroneousBooks shouldHaveSize 3
                    page0.hasNext.shouldBeTrue()
                    page0.hasPrevious.shouldBeFalse()

                    val page1 = repository.findErroneousBooks(
                        query = BookSearchQuery("", 1, 3, BookSourceFilter.All)
                    ) as ErroneousBookResult

                    page1.erroneousBooks shouldHaveSize 3
                    page1.hasNext.shouldBeTrue()
                    page1.hasPrevious.shouldBeTrue()

                    val page2 = repository.findErroneousBooks(
                        query = BookSearchQuery("", 2, 3, BookSourceFilter.All)
                    ) as ErroneousBookResult

                    page2.erroneousBooks shouldHaveSize 1
                    page2.hasNext.shouldBeFalse()
                    page2.hasPrevious.shouldBeTrue()
                }
            }
        }

        Given("findErroneousBooks with url-based failures") {
            When("failures lack a bookId but have a url") {
                Then("it should map them correctly as erroneous items without titles") {
                    val urlFailure = BookFailure(
                        bookId = null,
                        url = "https://example.com/failed",
                        errors = listOf(BookFailureDetail(BookFailureType.ACCESS_REFUSED, "Blocked by CF"))
                    )
                    failuresCollection.insertMany(listOf(urlFailure))

                    val result = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    )

                    (result is ErroneousBookResult) shouldBe true
                    val errResult = result as ErroneousBookResult
                    errResult.totalCount shouldBe 1
                    val item =
                        errResult.erroneousBooks.first() as InfrastructureErrorSummaryItem
                    item.detailUrl shouldBe "https://example.com/failed"
                    item.errors shouldBe listOf(
                        BookErrorDetail(
                            "ACCESS_REFUSED",
                            "Blocked by CF"
                        )
                    )
                }
            }
        }

        Given("findErroneousBooks upsert behavior") {
            When("books with duplicate bookIds are inserted") {
                Then("it should upsert and keep the latest occurrence with updated fields") {
                    val book = sampleCollectedBook("dup-1", title = "First Insert")
                    repository.saveCollectedBooks(listOf(book))
                    val book2 = sampleCollectedBook("dup-1", title = "Second Insert")
                    repository.saveCollectedBooks(listOf(book2))

                    val failures = listOf(
                        BookFailure(
                            bookId = "dup-1",
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "ERR"))
                        )
                    )
                    failuresCollection.insertMany(failures)

                    val result = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.All)
                    ) as ErroneousBookResult

                    result.totalCount shouldBe 1
                    result.erroneousBooks shouldHaveSize 1
                    result.erroneousBooks.first().id shouldBe "dup-1"
                    (result.erroneousBooks.first() as ValidationFailedSummaryItem).title shouldBe "Second Insert"
                }
            }
        }

        Given("erroneous books filtered by what is missing") {
            // Listed newest first: e, d, c, b, a (the list is sorted by failure id, newest first).
            val problems = listOf(
                Triple("a", BookSource.SCRAP, listOf(ValidationMessages.DESCRIPTION_MISSING, ValidationMessages.ISBN_MISSING)),
                Triple("b", BookSource.SCRAP, listOf(ValidationMessages.DESCRIPTION_MISSING)),
                Triple("c", BookSource.API, listOf(ValidationMessages.DESCRIPTION_MISSING, ValidationMessages.COVER_MISSING)),
                Triple("d", BookSource.API, listOf(ValidationMessages.AUTHORS_MISSING)),
                Triple(
                    "e",
                    BookSource.API,
                    listOf(ValidationMessages.DESCRIPTION_MISSING, ValidationMessages.COVER_MISSING, ValidationMessages.ISBN_MISSING),
                ),
            )

            suspend fun seed() {
                problems.forEach { (id, source, messages) ->
                    repository.saveCollectedBooks(listOf(sampleCollectedBook(id, source = source)))
                    failuresCollection.insertOne(
                        BookFailure(
                            bookId = id,
                            source = source,
                            errors = messages.map { BookFailureDetail(BookFailureType.VALIDATION, it) },
                        )
                    )
                }
            }

            suspend fun list(
                missing: Set<MissingField> = emptySet(),
                present: Set<MissingField> = emptySet(),
                source: BookSourceFilter = BookSourceFilter.All,
                afterId: String? = null,
                pageSize: Int = 10,
            ) = repository.findErroneousBooks(
                BookSearchQuery("", 0, pageSize, source, missing, present, afterId)
            ) as ErroneousBookResult

            When("the list is asked for the records missing a description") {
                Then("it holds those, newest first, and counts them") {
                    seed()
                    val result = list(missing = setOf(MissingField.DESCRIPTION))

                    result.erroneousBooks.map { it.id } shouldBe listOf("e", "c", "b", "a")
                    result.totalCount shouldBe 4
                }
            }

            When("several problems are asked for") {
                Then("a record must have all of them") {
                    seed()

                    list(missing = setOf(MissingField.DESCRIPTION, MissingField.ISBN)).erroneousBooks.map { it.id } shouldBe
                        listOf("e", "a")
                }
            }

            When("a field is asked to be present") {
                Then("the records that lack it are left out, and that composes with a missing field") {
                    seed()

                    list(present = setOf(MissingField.ISBN)).erroneousBooks.map { it.id } shouldBe listOf("d", "c", "b")
                    list(missing = setOf(MissingField.DESCRIPTION), present = setOf(MissingField.ISBN))
                        .erroneousBooks.map { it.id } shouldBe listOf("c", "b")
                }
            }

            When("the source is filtered too") {
                Then("both filters apply") {
                    seed()

                    list(missing = setOf(MissingField.COVER), source = BookSourceFilter.ApiOnly)
                        .erroneousBooks.map { it.id } shouldBe listOf("e", "c")
                    list(missing = setOf(MissingField.DESCRIPTION), source = BookSourceFilter.ScrapedOnly)
                        .erroneousBooks.map { it.id } shouldBe listOf("b", "a")
                }
            }

            When("a listed record is looked at") {
                Then("it names the mandatory fields it lacks") {
                    seed()
                    val listed = list().erroneousBooks

                    listed.first { it.id == "e" }.missingFields shouldBe
                        setOf(MissingField.DESCRIPTION, MissingField.COVER, MissingField.ISBN)
                    listed.first { it.id == "d" }.missingFields shouldBe setOf(MissingField.AUTHORS)
                }
            }

            When("the list starts after a listed record") {
                Then("the next records come, and the total still counts the whole filter") {
                    seed()
                    val next = list(afterId = "c")

                    next.erroneousBooks.map { it.id } shouldBe listOf("b", "a")
                    next.totalCount shouldBe 5
                }

                Then("it composes with a filter, and a page of one gives the next record to fix") {
                    seed()

                    list(missing = setOf(MissingField.DESCRIPTION), afterId = "e", pageSize = 1)
                        .erroneousBooks.map { it.id } shouldBe listOf("c")
                }
            }

            When("the record the list should start after no longer exists (it was just fixed)") {
                Then("the list simply starts at the beginning") {
                    seed()

                    list(afterId = "does-not-exist").erroneousBooks.map { it.id } shouldBe listOf("e", "d", "c", "b", "a")
                }
            }
        }

        Given("findErroneousBooks with source filters") {
            When("filtering by source") {
                Then("it should only return books matching the source filter") {
                    val failures = listOf(
                        BookFailure(
                            bookId = "scrap-1",
                            source = BookSource.SCRAP,
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "ERR"))
                        ),
                        BookFailure(
                            bookId = "api-1",
                            source = BookSource.API,
                            errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, "ERR"))
                        )
                    )
                    failuresCollection.insertMany(failures)

                    val books =
                        listOf(sampleCollectedBook("scrap-1"), sampleCollectedBook("api-1", source = BookSource.API))
                    repository.saveCollectedBooks(listOf(books[0]))
                    repository.saveCollectedBooks(listOf(books[1]))

                    val resultScrap = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.ScrapedOnly)
                    ) as ErroneousBookResult

                    resultScrap.totalCount shouldBe 1
                    resultScrap.erroneousBooks.first().id shouldBe "scrap-1"

                    val resultApi = repository.findErroneousBooks(
                        query = BookSearchQuery("", 0, 10, BookSourceFilter.ApiOnly)
                    ) as ErroneousBookResult

                    resultApi.totalCount shouldBe 1
                    resultApi.erroneousBooks.first().id shouldBe "api-1"
                }
            }
        }

        Given("a page that is scraped again") {
            When("the second scrape of the same id fails validation again with other values") {
                Then("one raw record and one failure row remain, holding the latest values and errors") {
                    val failureRepository = MongoBookFailureRepository(mongoDatabase)
                    val firstErrors = NonEmptyList(DefaultBookError("Missing ISBN"), emptyList())
                    val secondErrors = NonEmptyList(
                        DefaultBookError("Invalid cover"),
                        listOf(DefaultBookError("Missing title")),
                    )

                    repository.saveCollectedBooks(listOf(sampleCollectedBook("page-1", title = "First scrape")))
                    failureRepository.saveFailures(listOf(BookProcessFailure("page-1", firstErrors)), BookSource.SCRAP)
                    repository.saveCollectedBooks(listOf(sampleCollectedBook("page-1", title = "Second scrape")))
                    failureRepository.saveFailures(listOf(BookProcessFailure("page-1", secondErrors)), BookSource.SCRAP)

                    val records = booksCollection.find().toList()
                    records shouldHaveSize 1
                    records.single().brut.title shouldBe "Second scrape"
                    val failures = failuresCollection.find().toList()
                    failures shouldHaveSize 1
                    failures.single().errors.map { it.message } shouldBe listOf("Invalid cover", "Missing title")
                }
            }

            When("the second scrape lacks a field the first one found") {
                Then("the stored value stays: an absent value never erases a stored one") {
                    repository.saveCollectedBooks(listOf(sampleCollectedBook("page-2", description = "Old description")))
                    repository.saveCollectedBooks(listOf(sampleCollectedBook("page-2", description = null)))

                    booksCollection.find().toList().single().brut.description shouldBe "Old description"
                }
            }

            When("the second scrape is degraded (a page parsed by the wrong scraper: almost nothing found)") {
                Then("what the first scrape found is intact, and only the date of the last write moves") {
                    repository.saveCollectedBooks(
                        listOf(sampleCollectedBook("page-5", title = "Good title", collectedBy = "session-1"))
                    )
                    val first = booksCollection.find().toList().single().brut
                    delay(LATER_SCRAPE_DELAY_MS)
                    repository.saveCollectedBooks(
                        listOf(
                            CollectedBook(
                                BookInfo.ScrapedBookInfo(id = "page-5", title = "", detailUrl = "http://detail/page-5")
                            )
                        )
                    )

                    val second = booksCollection.find().toList().single().brut
                    second.title shouldBe "Good title"
                    second.isbn shouldBe first.isbn
                    second.cover shouldBe first.cover
                    second.description shouldBe first.description
                    second.authors shouldBe first.authors
                    second.createdAt shouldBe first.createdAt
                    second.updatedAt.shouldNotBeNull() shouldBeGreaterThan first.updatedAt.shouldNotBeNull()
                }
            }

            When("a first scrape finds almost nothing") {
                Then("the record is still created, with empty texts the stored model needs") {
                    repository.saveCollectedBooks(
                        listOf(
                            CollectedBook(
                                BookInfo.ScrapedBookInfo(id = "page-6", detailUrl = "http://detail/page-6")
                            )
                        )
                    )

                    val brut = booksCollection.find().toList().single().brut
                    brut.bookId shouldBe "page-6"
                    brut.title shouldBe ""
                    brut.isbn.shouldBeNull()
                }
            }

            When("the second scrape happens later and names another collector") {
                Then("the first-seen date and the first collector stay, the other fields and updatedAt are refreshed") {
                    repository.saveCollectedBooks(
                        listOf(sampleCollectedBook("page-3", title = "Early", collectedBy = "session-1"))
                    )
                    val first = booksCollection.find().toList().single().brut
                    delay(LATER_SCRAPE_DELAY_MS)
                    repository.saveCollectedBooks(
                        listOf(sampleCollectedBook("page-3", title = "Late", collectedBy = "session-2"))
                    )

                    val second = booksCollection.find().toList().single().brut
                    second.title shouldBe "Late"
                    second.createdAt shouldBe first.createdAt
                    second.collectedBy shouldBe "session-1"
                    second.updatedAt.shouldNotBeNull() shouldBeGreaterThan first.updatedAt.shouldNotBeNull()
                }
            }
        }

        Given("a collected record whose cover is a copy on the stack's storage") {
            val link = "https://www.gutenberg.org/cache/epub/1/pg1.cover.medium.jpg"
            val copy = "/storage/v1/object/public/images/books-cover/${"d".repeat(64)}.jpg"
            fun record(cover: String?, originalCover: String?) = CollectedBook(
                BookInfo.ScrapedBookInfo(
                    id = "copy-page",
                    title = "Copied cover",
                    cover = cover,
                    originalCover = originalCover,
                    detailUrl = "http://detail/copy-page",
                ),
            )
            suspend fun storedCovers() = booksCollection.find().toList().single().brut.let { it.cover to it.originalCover }

            When("it is saved") {
                Then("the copy and the source's link are stored, and the link finds the copy") {
                    repository.saveCollectedBooks(listOf(record(cover = copy, originalCover = link)))

                    storedCovers() shouldBe (copy to link)
                    MongoCoverCopyFinder(mongoDatabase).find(setOf(link, "https://covers.openlibrary.org/b/id/1-L.jpg")) shouldBe
                        mapOf(link to copy)
                }
            }

            When("the page is scraped again without a cover") {
                Then("the copy and the original stay, like any value a scrape did not find") {
                    repository.saveCollectedBooks(listOf(record(cover = copy, originalCover = link)))
                    repository.saveCollectedBooks(listOf(record(cover = null, originalCover = null)))

                    storedCovers() shouldBe (copy to link)
                }
            }

            When("the page is scraped again with the source's link as its cover") {
                Then("the original is removed, and the link no longer finds a copy") {
                    repository.saveCollectedBooks(listOf(record(cover = copy, originalCover = link)))
                    repository.saveCollectedBooks(listOf(record(cover = link, originalCover = null)))

                    storedCovers() shouldBe (link to null)
                    MongoCoverCopyFinder(mongoDatabase).find(setOf(link)) shouldBe emptyMap()
                }
            }
        }

        Given("the same page saved by many workers at the same moment") {
            When("all of them save the same batch of pages in parallel") {
                Then("one raw record and one failure row remain per page and nobody gets an error") {
                    ensureUniqueIndexes()
                    val failureRepository = MongoBookFailureRepository(mongoDatabase)
                    val errors = NonEmptyList(DefaultBookError("Missing ISBN"), emptyList())
                    val pageIds = (1..PARALLEL_PAGES).map { "shared-page-$it" }

                    coroutineScope {
                        (1..PARALLEL_WORKERS).map { worker ->
                            async(Dispatchers.Default) {
                                repository.saveCollectedBooks(
                                    pageIds.map { sampleCollectedBook(it, title = "Worker $worker") }
                                )
                                failureRepository.saveFailures(
                                    pageIds.map { BookProcessFailure(it, errors) },
                                    BookSource.SCRAP,
                                )
                            }
                        }.awaitAll()
                    }

                    booksCollection.countDocuments() shouldBe PARALLEL_PAGES
                    failuresCollection.countDocuments() shouldBe PARALLEL_PAGES
                }
            }
        }

        Given("a bulk of upserts that keeps hitting a duplicate key") {
            When("the second run fails the same way") {
                Then("the error is raised and nothing is written") {
                    val scratch = mongoDatabase.getCollection<Document>("bulk-retry-scratch")
                    scratch.drop()
                    scratch.createIndex(Indexes.ascending("slot"), IndexOptions().unique(true))
                    scratch.insertOne(Document("name", "taken").append("slot", 1))

                    val clash = UpdateOneModel<Document>(
                        Filters.eq("name", "other"),
                        Updates.set("slot", 1),
                        UpdateOptions().upsert(true),
                    )

                    shouldThrow<MongoBulkWriteException> { scratch.bulkUpsertRetryingDuplicateKey(listOf(clash)) }
                    scratch.countDocuments() shouldBe 1
                }
            }

            When("the error is not a duplicate key") {
                Then("it is raised unchanged") {
                    val scratch = mongoDatabase.getCollection<Document>("bulk-retry-scratch")
                    scratch.drop()
                    val invalid = UpdateOneModel<Document>(
                        Filters.eq("name", "x"),
                        Updates.set("_id", "changed"),
                        UpdateOptions().upsert(true),
                    )
                    scratch.insertOne(Document("name", "x"))

                    shouldThrow<MongoException> { scratch.bulkUpsertRetryingDuplicateKey(listOf(invalid)) }
                }
            }
        }
    }
}

private const val PARALLEL_WORKERS = 24
private const val PARALLEL_PAGES = 30
private const val LATER_SCRAPE_DELAY_MS = 25L
