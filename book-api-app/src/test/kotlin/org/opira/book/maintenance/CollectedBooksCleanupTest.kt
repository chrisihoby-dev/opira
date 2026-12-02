package org.opira.book.maintenance

import com.mongodb.client.model.Filters
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.opira.bookapi.maintenance.CollectedBooksCleanup
import org.opira.common.utils.scrapedBookId
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val ISBN_A = "9780306406157"
private const val ISBN_B = "9780134757599"
private val NOW: Instant = Instant.parse("2026-11-08T12:00:00Z")
private const val PAGE = "https://shop.example/p/maybe-a-note-would-help"

class CollectedBooksCleanupTest : BehaviorSpec() {

    init {
        val container = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(27017)
        install(TestContainerProjectExtension(container))

        val database = createMongoDatabase("mongodb://${container.host}:${container.getMappedPort(27017)}", "cleanup-test-db")
        val collected = database.getCollection<Document>("collected-books")
        val failures = database.getCollection<Document>("book-failures")
        val books = database.getCollection<Document>("books")
        val cleanup = CollectedBooksCleanup(database, batchSize = 7)

        fun dateOf(daysAgo: Long) = Date.from(NOW.minus(Duration.ofDays(daysAgo)))

        suspend fun raw(
            bookId: String,
            isbn: String?,
            url: String = "$PAGE?ean=$bookId",
            daysAgo: Long = 1,
            source: String = "SCRAP",
            title: String = "Title $bookId",
        ) = collected.insertOne(
            Document("source", source).append(
                "brut",
                Document("bookId", bookId).append("title", title).append("isbn", isbn).append("detailUrl", url)
                    .append("createdAt", dateOf(daysAgo)).append("updatedAt", dateOf(daysAgo)),
            )
        )

        suspend fun failure(bookId: String, message: String = "Missing title", source: String = "SCRAP") =
            failures.insertOne(
                Document("bookId", bookId).append("source", source).append("createdAt", dateOf(1))
                    .append("errors", listOf(Document("type", "VALIDATION").append("message", message)))
            )

        suspend fun validBook(isbn: String) = books.insertOne(Document("isbn", isbn).append("title", "Valid $isbn"))

        suspend fun recordIds() = collected.find().toList().map { it.get("brut", Document::class.java).getString("bookId") }
        suspend fun failureIds() = failures.find().toList().map { it.getString("bookId") }
        suspend fun failureMessages() = failures.find().toList()
            .flatMap { row -> row.getList("errors", Document::class.java).map { it.getString("message") } }

        // Not beforeEach: that runs before each leaf, i.e. after the When block that seeded the data.
        beforeContainer {
            collected.deleteMany(Filters.empty())
            failures.deleteMany(Filters.empty())
            books.deleteMany(Filters.empty())
        }

        Given("the example book: one page stored 18 times with 17 failure rows, and the fixed book in books") {
            suspend fun seed() {
                (1..18).forEach { n -> raw("legacy-$n", ISBN_A, url = "$PAGE?ean=$n&bkshp-astro=t", daysAgo = n.toLong()) }
                (1..17).forEach { n -> failure("legacy-$n") }
                validBook(ISBN_A)
                raw("other-page", ISBN_B, url = "https://shop.example/p/other", daysAgo = 3)
                validBook(ISBN_B)
            }

            When("it runs as a dry run") {
                seed()
                val report = cleanup.run(apply = false)

                Then("it reports what it would do and changes nothing") {
                    report.dryRun shouldBe true
                    report.recordsScanned shouldBe 19
                    report.pagesMerged shouldBe 2
                    report.duplicateRecordsRemoved shouldBe 17
                    report.duplicateFailureRowsRemoved shouldBe 16
                    report.resolvedRecordsWithFailure shouldBe 1
                    report.resolvedFailureRows shouldBe 1
                    report.resolvedRecordsWithoutFailure shouldBe 1
                    report.deletedRecords shouldBe 0
                    collected.countDocuments() shouldBe 19
                    failures.countDocuments() shouldBe 17
                }
            }

            When("it runs for real") {
                seed()
                val report = cleanup.run(apply = true)

                Then("nothing of the resolved pages is left, in either collection") {
                    recordIds().shouldHaveSize(0)
                    failureIds().shouldHaveSize(0)
                    report.deletedRecords shouldBe 19
                    report.deletedFailureRows shouldBe 17
                    books.countDocuments() shouldBe 2
                }
            }
        }

        Given("a page stored three times whose book is not resolved") {
            val pageId = scrapedBookId(PAGE)

            When("only the oldest scrape has a failure row") {
                raw("a", ISBN_A, url = "$PAGE?x=1", daysAgo = 5, title = "oldest")
                raw("b", ISBN_A, url = "$PAGE?x=2", daysAgo = 3, title = "middle")
                raw("c", ISBN_A, url = PAGE, daysAgo = 1, title = "newest")
                failure("a", message = "old error")
                val report = cleanup.run(apply = true)

                Then("the newest record stays under the page id and keeps the one failure row of the page") {
                    recordIds() shouldBe listOf(pageId)
                    collected.find().toList().single().get("brut", Document::class.java).getString("title") shouldBe "newest"
                    failureIds() shouldBe listOf(pageId)
                    failureMessages() shouldBe listOf("old error")
                    report.pagesMerged shouldBe 1
                    report.duplicateRecordsRemoved shouldBe 2
                    report.duplicateFailureRowsRemoved shouldBe 0
                    report.recordsRekeyed shouldBe 1
                    report.unknownRecords shouldBe 0
                }
            }

            When("the newest scrape has its own failure row") {
                raw("a", ISBN_A, url = "$PAGE?x=1", daysAgo = 5)
                raw("c", ISBN_A, url = PAGE, daysAgo = 1)
                failure("a", message = "old error")
                failure("c", message = "new error")
                val report = cleanup.run(apply = true)

                Then("its failure row is the one kept") {
                    recordIds() shouldBe listOf(pageId)
                    failureIds() shouldBe listOf(pageId)
                    failureMessages() shouldBe listOf("new error")
                    report.duplicateFailureRowsRemoved shouldBe 1
                }
            }

            When("no scrape has a failure row") {
                raw("a", ISBN_A, url = "$PAGE?x=1", daysAgo = 5)
                raw("c", ISBN_A, url = PAGE, daysAgo = 1)
                val report = cleanup.run(apply = true)

                Then("one record stays and it is reported as left alone") {
                    recordIds() shouldBe listOf(pageId)
                    failureIds().shouldHaveSize(0)
                    report.unknownRecords shouldBe 1
                }
            }
        }

        Given("a page that is already clean") {
            When("the clean-up runs") {
                val pageId = scrapedBookId(PAGE)
                raw(pageId, ISBN_A, url = PAGE)
                failure(pageId)
                val report = cleanup.run(apply = true)

                Then("nothing changes") {
                    recordIds() shouldBe listOf(pageId)
                    failureIds() shouldBe listOf(pageId)
                    report.pagesMerged shouldBe 0
                    report.recordsRekeyed shouldBe 0
                    report.deletedRecords shouldBe 0
                }
            }
        }

        Given("a legacy record that is newer than the record already holding the page id") {
            When("the clean-up runs") {
                val pageId = scrapedBookId(PAGE)
                raw(pageId, ISBN_A, url = PAGE, daysAgo = 5, title = "with page id")
                failure(pageId, message = "page id error")
                raw("legacy", ISBN_A, url = "$PAGE?x=1", daysAgo = 1, title = "legacy")
                failure("legacy", message = "legacy error")
                cleanup.run(apply = true)

                Then("the newer data wins and takes the page id without a clash on the unique index") {
                    recordIds() shouldBe listOf(pageId)
                    collected.find().toList().single().get("brut", Document::class.java).getString("title") shouldBe "legacy"
                    failureIds() shouldBe listOf(pageId)
                    failureMessages() shouldBe listOf("legacy error")
                }
            }
        }

        Given("API records and records of unknown status") {
            When("the clean-up runs") {
                validBook(ISBN_A)
                raw("api-resolved-failing", ISBN_A, url = "https://catalog.example/1", source = "API")
                failure("api-resolved-failing", source = "API")
                raw("api-resolved-valid", ISBN_A, url = "https://catalog.example/2", source = "API")
                raw("api-open", ISBN_B, url = "https://catalog.example/3", source = "API")
                failure("api-open", source = "API")
                raw("api-unknown", ISBN_B, url = "https://catalog.example/4", source = "API")
                val report = cleanup.run(apply = true)

                Then("only the resolved ones go, and the unknown one is reported and kept") {
                    recordIds().shouldContainExactlyInAnyOrder("api-open", "api-unknown")
                    failureIds() shouldBe listOf("api-open")
                    report.resolvedRecordsWithFailure shouldBe 1
                    report.resolvedRecordsWithoutFailure shouldBe 1
                    report.unknownRecords shouldBe 1
                }
            }
        }

        Given("ISBNs written in different forms") {
            When("a record has an ISBN-10 and a Gutenberg ebook number, and books hold the ISBN-13 and the same number") {
                validBook(ISBN_A)
                validBook("1342")
                raw("isbn10", "0-306-40615-2", source = "API", url = "https://catalog.example/5")
                raw("ebook", "1342", source = "API", url = "https://catalog.example/6")
                failure("isbn10", source = "API")
                cleanup.run(apply = true)

                Then("both are recognized as resolved") {
                    recordIds().shouldHaveSize(0)
                    failureIds().shouldHaveSize(0)
                }
            }
        }

        Given("a record with an ISBN-13 whose edition is stored under its ISBN-10") {
            When("the clean-up runs") {
                validBook("0306406152")
                raw("isbn13", ISBN_A, source = "API", url = "https://catalog.example/8")
                failure("isbn13", source = "API")
                cleanup.run(apply = true)

                Then("it is recognized as resolved") {
                    recordIds().shouldHaveSize(0)
                    failureIds().shouldHaveSize(0)
                }
            }
        }

        Given("a page whose scrapes show two different ISBNs") {
            When("the clean-up runs") {
                raw("x", ISBN_A, url = "$PAGE?x=1", daysAgo = 3)
                raw("y", ISBN_B, url = "$PAGE?x=2", daysAgo = 1)
                failure("y")
                val report = cleanup.run(apply = false)

                Then("the page is reported by id, for a manual look") {
                    report.pagesWithSeveralIsbns shouldBe 1
                    report.sampleOfPagesWithSeveralIsbns shouldContain scrapedBookId(PAGE)
                }
            }
        }

        Given("a failure row whose record is missing") {
            When("the clean-up runs") {
                failure("ghost")
                val report = cleanup.run(apply = true)

                Then("it is counted and left alone") {
                    report.orphanFailureRows shouldBe 1
                    failureIds() shouldBe listOf("ghost")
                }
            }
        }

        Given("data that was already cleaned") {
            When("the clean-up runs again") {
                (1..4).forEach { n -> raw("legacy-$n", ISBN_A, url = "$PAGE?ean=$n", daysAgo = n.toLong()) }
                failure("legacy-4")
                raw("api-1", ISBN_B, source = "API", url = "https://catalog.example/7")
                validBook(ISBN_B)
                cleanup.run(apply = true)
                val second = cleanup.run(apply = true)

                Then("there is nothing left to do") {
                    second.pagesMerged shouldBe 0
                    second.recordsRekeyed shouldBe 0
                    second.duplicateRecordsRemoved shouldBe 0
                    second.resolvedRecordsWithFailure shouldBe 0
                    second.resolvedRecordsWithoutFailure shouldBe 0
                    second.deletedRecords shouldBe 0
                    second.deletedFailureRows shouldBe 0
                }
            }
        }
    }
}
