package org.opira.book.adapters.outbound.persistence

import arrow.core.NonEmptyList
import arrow.core.nonEmptyListOf
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.toList
import org.opira.book.domain.model.book.model.AccessRefusedError
import org.opira.book.domain.model.book.model.DomainBaseBookErrorWithId
import org.opira.book.domain.model.book.model.PageParsingError
import org.opira.book.domain.model.book.model.SourceUnavailableError
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookSource
import org.opira.book.domain.model.book.response.BookProcessFailure
import org.opira.book.domain.model.book.response.DefaultBookError
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFailureRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailure
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

class MongoBookFailureRepositoryTest : BehaviorSpec() {

    init {
        // Define ObjectId strings for test data
        val bookId1 = "book-1"
        val bookId2 = "book-2"

        // Set up a MongoDB container
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest"))
            .withExposedPorts(27017)

        install(TestContainerProjectExtension(mongoDBContainer))

        // Get MongoDB connection string
        val mongoHost = mongoDBContainer.host
        val mongoPort = mongoDBContainer.getMappedPort(27017)
        val mongoConnectionString = "mongodb://$mongoHost:$mongoPort"

        // Set up MongoDB client and repository
        val mongoClient = createMongoClient(mongoConnectionString)
        val mongoDatabase = createMongoDatabase(mongoConnectionString, "test-db")
        val repository = MongoBookFailureRepository(mongoDatabase)
        val bookFailureCollection = mongoDatabase.getCollection<BookFailure>("book-failures")

        // Test data
        val failure1 = BookProcessFailure(
            bookId = bookId1,
            errors = NonEmptyList(
                DefaultBookError("Invalid ISBN"),
                listOf(DefaultBookError("Missing title"))
            )
        )

        val failure2 = BookProcessFailure(
            bookId = bookId2,
            errors = NonEmptyList(
                DefaultBookError("Price format error"),
                emptyList()
            )
        )

        beforeEach {
            // Clean up the database before each test
            bookFailureCollection.drop()
        }

        afterSpec {
            // Close the MongoDB client after all tests
            mongoClient.close()
        }

        Given("the errors of two books, only one of which still has a failure row") {
            When("the rows are rewritten") {
                Then("the row takes the new errors and keeps its source, and the other book gets no row") {
                    repository.saveFailures(listOf(failure1), BookSource.SCRAP)

                    repository.rewriteBookErrors(
                        nonEmptyListOf(
                            DomainBaseBookErrorWithId(bookId1, "Cover Image should be provided"),
                            DomainBaseBookErrorWithId(bookId2, "Isbn should be provided"),
                        )
                    )

                    val row = bookFailureCollection.find().toList().single()
                    row.bookId shouldBe bookId1
                    row.source shouldBe BookSource.SCRAP
                    row.errors.map { it.type to it.message } shouldBe
                        listOf(BookFailureType.VALIDATION to "Cover Image should be provided")
                }
            }
        }

        Given("a MongoDB repository for book failures") {
            When("saveFailure is called with a single failure") {
                Then("the failure should be saved to the database") {
                    repository.saveFailure(failure1)

                    val savedFailures = bookFailureCollection.find().toList()
                    savedFailures shouldHaveSize 1

                    val savedFailure = savedFailures.first()
                    savedFailure.bookId shouldBe bookId1
                    savedFailure.errors shouldHaveSize 2
                    savedFailure.errors[0].message shouldBe "Invalid ISBN"
                    savedFailure.errors[0].type shouldBe BookFailureType.VALIDATION
                    savedFailure.errors[1].message shouldBe "Missing title"
                    savedFailure.errors[1].type shouldBe BookFailureType.VALIDATION
                }
            }

            When("saveFailures is called with multiple failures") {
                Then("all failures should be saved to the database") {
                    repository.saveFailures(listOf(failure1, failure2))

                    val savedFailures = bookFailureCollection.find().toList()
                    savedFailures shouldHaveSize 2

                    // Find failure1 by bookId
                    val savedFailure1 = savedFailures.find { it.bookId == bookId1 }
                    savedFailure1?.errors?.shouldHaveSize(2)
                    savedFailure1?.errors?.get(0)?.message?.shouldBe("Invalid ISBN")
                    savedFailure1?.errors?.get(0)?.type?.shouldBe(BookFailureType.VALIDATION)
                    savedFailure1?.errors?.get(1)?.message?.shouldBe("Missing title")
                    savedFailure1?.errors?.get(1)?.type?.shouldBe(BookFailureType.VALIDATION)

                    // Find failure2 by bookId
                    val savedFailure2 = savedFailures.find { it.bookId == bookId2 }
                    savedFailure2?.errors?.shouldHaveSize(1)
                    savedFailure2?.errors?.get(0)?.message?.shouldBe("Price format error")
                    savedFailure2?.errors?.get(0)?.type?.shouldBe(BookFailureType.VALIDATION)
                }
            }
        }

        Given("a MongoDB repository with existing failures") {
            beforeTest {
                repository.saveFailure(failure1)
            }

            When("saveFailure is called with a new failure") {
                Then("the new failure should be added") {
                    repository.saveFailure(failure2)

                    val savedFailures = bookFailureCollection.find().toList()
                    savedFailures shouldHaveSize 2

                    // Verify both failures exist
                    savedFailures.map { it.bookId }.toSet() shouldBe setOf(bookId1, bookId2)
                }
            }

            When("saveFailure is called with an existing bookId") {
                Then("a new document should be created (not updated)") {
                    val updatedFailure = BookProcessFailure(
                        bookId = bookId1,
                        errors = NonEmptyList(
                            DefaultBookError("Updated error"),
                            emptyList()
                        )
                    )

                    repository.saveFailure(updatedFailure)

                    val savedFailures = bookFailureCollection.find().toList()
                    savedFailures shouldHaveSize 2

                    // Both documents should have the same bookId
                    val bookId1Failures = savedFailures.filter { it.bookId == bookId1 }
                    bookId1Failures shouldHaveSize 2

                    // Verify one has the original errors and one has the updated error
                    val errorLists = bookId1Failures.map { it.errors.map { err -> err.message } }
                    errorLists.any { it.contains("Invalid ISBN") && it.contains("Missing title") } shouldBe true
                    errorLists.any { it.contains("Updated error") } shouldBe true
                }
            }
        }
        Given("a MongoDB repository handling BaseBookDomainError") {
            When("saveBookErrors is called with external errors") {
                Then("they should be mapped to the correct BookFailureType and saved") {
                    val errors = NonEmptyList(
                        AccessRefusedError("HTTP 403", url = "https://example.com/bot"),
                        listOf(
                            PageParsingError("Missing div", pageUrl = "https://example.com/parse"),
                            SourceUnavailableError("500 Internal Error", url = "https://example.com/source")
                        )
                    )

                    repository.saveBookErrors(BookSource.SCRAP, errors)

                    val savedFailures = bookFailureCollection.find().toList()
                    savedFailures shouldHaveSize 3

                    val botFailure = savedFailures.find { it.url == "https://example.com/bot" }
                    botFailure?.errors?.get(0)?.type shouldBe BookFailureType.ACCESS_REFUSED

                    val parseFailure = savedFailures.find { it.url == "https://example.com/parse" }
                    parseFailure?.errors?.get(0)?.type shouldBe BookFailureType.PAGE_PARSING_ERROR

                    val sourceFailure = savedFailures.find { it.url == "https://example.com/source" }
                    sourceFailure?.errors?.get(0)?.type shouldBe BookFailureType.SOURCE_UNAVAILABLE
                }
            }
        }
    }
}
