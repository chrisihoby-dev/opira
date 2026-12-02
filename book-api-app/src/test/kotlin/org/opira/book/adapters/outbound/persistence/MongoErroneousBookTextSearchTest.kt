package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.types.shouldBeInstanceOf
import org.bson.Document
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.ErroneousBookResult
import org.opira.book.domain.model.book.scraped.BookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.bookapi.application.adapters.outbound.persistence.MongoCollectedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailure
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureDetail
import org.opira.bookapi.application.adapters.outbound.persistence.model.BookFailureType
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val MONGO_PORT = 27017
private const val BIG_PAGE = 50
private const val PAGE_URL = "https://example.com/page-1"

private fun book(id: String, title: String, description: String = "plain", authors: List<String> = listOf("Someone")) =
    CollectedBook(
        BookInfo.ScrapedBookInfo(
            id = id,
            title = title,
            price = "12.50",
            cover = "http://cover/$id",
            category = "Cat1",
            detailUrl = "http://detail/$id",
            description = description,
            isbn = "ISBN-$id",
            language = "en",
            authors = authors,
            publishedDate = "2020-01-01",
            pageCount = 200,
            collectedBy = null,
        ),
    )

private fun failureOf(bookId: String, message: String) =
    BookFailure(bookId = bookId, errors = listOf(BookFailureDetail(BookFailureType.VALIDATION, message)))

/**
 * The erroneous-books search on the real text indexes (the ones migration 1 creates), with the word rule of the book
 * search: every word is required, common words are not, a phrase stays a phrase, `-word` excludes.
 */
class MongoErroneousBookTextSearchTest : BehaviorSpec() {
    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(mongoDBContainer))

        val connectionString = "mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(MONGO_PORT)}"
        val mongoClient = createMongoClient(connectionString)
        val database = createMongoDatabase(connectionString, "test-db-erroneous-text")
        val repository = MongoCollectedBookRepository(database)
        val collected = database.getCollection<Document>("collected-books")
        val failures = database.getCollection<BookFailure>("book-failures")

        /** The record id of each failure found; for the failure that has no record, its url. */
        suspend fun found(term: String, source: BookSourceFilter = BookSourceFilter.All): List<String> {
            val result = repository.findErroneousBooks(BookSearchQuery(term, 0, BIG_PAGE, source))
            return result.shouldBeInstanceOf<ErroneousBookResult>().erroneousBooks
                .map { item -> item.detailUrl.takeIf { it == PAGE_URL } ?: item.id }
        }

        beforeSpec {
            val indexOptions = IndexOptions().defaultLanguage("none").languageOverride("none")
            collected.createIndex(
                Indexes.compoundIndex(
                    Indexes.text("brut.title"),
                    Indexes.text("brut.description"),
                    Indexes.text("brut.authors"),
                    Indexes.text("brut.isbn"),
                ),
                indexOptions,
            )
            failures.createIndex(Indexes.compoundIndex(Indexes.text("url"), Indexes.text("errors.message")), indexOptions)

            collected.deleteMany(Filters.empty())
            failures.deleteMany(Filters.empty())
            repository.saveCollectedBooks(
                listOf(
                    book("love-war", "Love and War"),
                    book("love-only", "Love Letters", description = "and more and more"),
                    book("war-only", "War Stories", description = "and and and"),
                    book("king-stephen", "Misery", authors = listOf("Stephen King")),
                    book("fry-stephen", "Moab", authors = listOf("Stephen Fry")),
                    book("king-stan", "Ghost", authors = listOf("Stan King")),
                    book("hobbit", "The Hobbit"),
                ),
            )
            failures.insertMany(
                listOf(
                    failureOf("love-war", "Description should be provided"),
                    failureOf("love-only", "ISBN should be provided"),
                    failureOf("war-only", "Price should be provided"),
                    failureOf("king-stephen", "Price should be provided"),
                    failureOf("fry-stephen", "Price should be provided"),
                    failureOf("king-stan", "Price should be provided"),
                    failureOf("hobbit", "Price should be provided"),
                    BookFailure(
                        bookId = null,
                        url = PAGE_URL,
                        errors = listOf(BookFailureDetail(BookFailureType.PAGE_PARSING_ERROR, "Failed reading the page")),
                    ),
                ),
            )
        }

        afterSpec { mongoClient.close() }

        Given("failures of books that have `and` in their text") {
            When("a search has two words and a common one between them (love and war)") {
                Then("only the book with both words is found, not every book that has `and`") {
                    found("love and war") shouldContainExactlyInAnyOrder listOf("love-war")
                }
            }
            When("a search has only a common word (the)") {
                Then("it still searches, with that word required") {
                    found("the") shouldContainExactlyInAnyOrder listOf("hobbit", PAGE_URL)
                }
            }
        }

        Given("failures of books by authors who share a first or a last name") {
            When("a full name is searched") {
                Then("the books by that author are found, not those by either name") {
                    found("stephen king") shouldContainExactlyInAnyOrder listOf("king-stephen")
                }
            }
            When("a word is searched and another excluded") {
                Then("the excluded word's books are left out") {
                    found("king -stephen") shouldContainExactlyInAnyOrder listOf("king-stan")
                }
            }
        }

        Given("a quoted phrase") {
            When("it is the title's words in order") {
                Then("it finds that book") {
                    found("\"love and war\"") shouldContainExactlyInAnyOrder listOf("love-war")
                }
            }
            When("the same words are in the text but not together") {
                Then("it does not find that book") {
                    found("\"war and love\"").shouldBeEmpty()
                }
            }
        }

        Given("failure messages as the text searched") {
            When("two words of a message are searched") {
                Then("only the failures whose message has both are found, not every message with either") {
                    found("description provided") shouldContainExactlyInAnyOrder listOf("love-war")
                }
            }
            When("a word of the message of a failure that has no book is searched") {
                Then("that failure is found") {
                    found("failed reading") shouldContainExactlyInAnyOrder listOf(PAGE_URL)
                }
            }
        }

        Given("a term that is exactly an id or a url") {
            When("the record id is searched") {
                Then("that failure is found although no text matches") {
                    found("war-only") shouldContainExactlyInAnyOrder listOf("war-only")
                }
            }
            When("the url is searched") {
                Then("that failure is found") {
                    found(PAGE_URL) shouldContainExactlyInAnyOrder listOf(PAGE_URL)
                }
            }
        }

        Given("text that holds nothing searchable") {
            When("it is punctuation or a lone quote") {
                Then("nothing is found, and there is no error") {
                    found("&").shouldBeEmpty()
                    found("\"").shouldBeEmpty()
                    found("\\").shouldBeEmpty()
                }
            }
        }

        Given("a search with a source filter") {
            When("the words and the source both apply") {
                Then("the result is the failures that meet both") {
                    found("stephen king", BookSourceFilter.ScrapedOnly) shouldContainExactlyInAnyOrder listOf("king-stephen")
                    found("stephen king", BookSourceFilter.ApiOnly).shouldBeEmpty()
                }
            }
        }
    }
}
