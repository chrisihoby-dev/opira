package org.opira.book.adapters.outbound.persistence

import com.mongodb.client.model.Aggregates
import com.mongodb.client.model.Projections
import io.kotest.core.extensions.install
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.extensions.testcontainers.TestContainerProjectExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.flow.toList
import org.bson.Document
import org.opira.book.domain.model.book.entity.BookEntity
import org.opira.book.domain.model.book.model.BookFacets
import org.opira.book.domain.model.book.model.BookResult
import org.opira.book.domain.model.book.model.BookSearchFilters
import org.opira.book.domain.model.book.model.BookSearchQuery
import org.opira.book.domain.model.book.model.BookSource
import org.opira.book.domain.model.book.model.BookSourceFilter
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.book.domain.model.book.model.MAX_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.MIN_PUBLICATION_YEAR
import org.opira.book.domain.model.book.model.publishedYearOrNull
import org.opira.bookapi.application.adapters.outbound.persistence.MongoBookFacets
import org.opira.bookapi.application.adapters.outbound.persistence.MongoValidatedBookRepository
import org.opira.bookapi.application.adapters.outbound.persistence.PUBLISHED_YEAR_EXPRESSION
import org.opira.bookapi.infrastructure.config.createMongoClient
import org.opira.bookapi.infrastructure.config.createMongoDatabase
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

private const val PAGE_SIZE = 3
private const val BIG_PAGE = 50

private fun book(
    isbn: String,
    title: String,
    source: BookSource,
    language: String?,
    published: String?,
    categories: List<String>,
    authors: List<String>,
) = BookEntity(
    isbn = isbn,
    title = title,
    coverImage = "http://example.com/$isbn.jpg",
    description = "About $title",
    categories = categories,
    authors = authors,
    id = isbn,
    publishedDate = published,
    language = language,
    source = source,
)

class MongoBookSearchFacetsTest : BehaviorSpec() {
    init {
        val mongoDBContainer = GenericContainer(DockerImageName.parse("mongo:latest")).withExposedPorts(MONGO_PORT)
        install(TestContainerProjectExtension(mongoDBContainer))

        val connectionString = "mongodb://${mongoDBContainer.host}:${mongoDBContainer.getMappedPort(MONGO_PORT)}"
        val mongoClient = createMongoClient(connectionString)
        val database = createMongoDatabase(connectionString, "test-db-facets")
        val repository = MongoValidatedBookRepository(database)
        val facets = MongoBookFacets(database)

        // Three spellings of English, three date shapes, a compound category, a defect year, an undated book.
        val dinosaurs = book(
            "1000000001", "Alpha Dinosaurs", BookSource.Scrap, "en", "2004-05-01",
            listOf("Dinosaurs -- Juvenile literature", "Science"), listOf("Ann Author"),
        )
        val fictionScraped = book(
            "1000000002", "Beta Fiction", BookSource.Scrap, "English", "Feb 1, 2004",
            listOf("Fiction"), listOf("Ann Author", "Bob Writer"),
        )
        val fictionApi = book(
            "1000000003", "Gamma Fiction", BookSource.Api, "eng", "1999",
            listOf("fiction", "Mystery"), listOf("Bob Writer"),
        )
        val french = book(
            "1000000004", "Delta Livre", BookSource.Scrap, "fr", "1999-12",
            listOf("Fiction"), listOf("Claire Auteur"),
        )
        val german = book(
            "1000000005", "Epsilon Buch", BookSource.Scrap, "German", "2014-03-13T00:00:00+01:00",
            listOf("Science"), listOf("Dieter Autor"),
        )
        val undated = book("1000000006", "Zeta Undated", BookSource.Api, null, null, emptyList(), listOf("Ann Author"))
        // Lists the same author twice, as 732 of the 48,201 books in the real data do: it must count once.
        val defect = book(
            "1000000007", "Eta Defect", BookSource.Api, "und", "1111",
            listOf("Fiction"), listOf("Ann Author", "Ann Author"),
        )
        val allBooks = listOf(dinosaurs, fictionScraped, fictionApi, french, german, undated, defect)

        suspend fun titles(query: BookSearchQuery): List<String?> =
            (repository.findBooksBySearchTerm(query) as BookResult).books.map { it.title }

        fun search(
            term: String = "",
            filters: BookSearchFilters = BookSearchFilters(),
            source: BookSourceFilter = BookSourceFilter.All,
            afterId: String? = null,
            pageSize: Int = BIG_PAGE,
        ) = BookSearchQuery(term, page = 0, pageSize = pageSize, sourceFilter = source, afterId = afterId, filters = filters)

        suspend fun facetsOf(query: BookSearchQuery): BookFacets = facets.fetchFacets(query).shouldNotBeNull()

        beforeSpec {
            repository.deleteAll()
            repository.saveBooks(allBooks)
        }

        afterSpec { mongoClient.close() }

        Given("books in several spellings of language, date and category") {
            When("the search filters on a language") {
                Then("every stored spelling of it matches, and no other language") {
                    titles(search(filters = BookSearchFilters(languages = setOf("en")))) shouldContainExactlyInAnyOrder
                        listOf("Alpha Dinosaurs", "Beta Fiction", "Gamma Fiction")
                    titles(search(filters = BookSearchFilters(languages = setOf("fr")))) shouldBe listOf("Delta Livre")
                    titles(search(filters = BookSearchFilters(languages = setOf("de")))) shouldBe listOf("Epsilon Buch")
                }

                Then("several languages are any-of") {
                    titles(search(filters = BookSearchFilters(languages = setOf("fr", "de")))) shouldContainExactlyInAnyOrder
                        listOf("Delta Livre", "Epsilon Buch")
                }

                Then("a language no book has keeps nothing") {
                    titles(search(filters = BookSearchFilters(languages = setOf("ja")))).shouldBeEmpty()
                }
            }

            When("the search filters on a category") {
                Then("the key matches the heading in any case, and the compound forms of it") {
                    titles(search(filters = BookSearchFilters(categories = setOf("fiction")))) shouldContainExactlyInAnyOrder
                        listOf("Beta Fiction", "Gamma Fiction", "Delta Livre", "Eta Defect")
                    titles(search(filters = BookSearchFilters(categories = setOf("dinosaurs")))) shouldBe
                        listOf("Alpha Dinosaurs")
                }

                Then("a key that is only part of a heading does not match it") {
                    titles(search(filters = BookSearchFilters(categories = setOf("fic")))).shouldBeEmpty()
                    titles(search(filters = BookSearchFilters(categories = setOf("dinosaur")))).shouldBeEmpty()
                }

                Then("a value written with a subdivision filters on its heading, like the facet does") {
                    titles(search(filters = BookSearchFilters(categories = setOf("Dinosaurs -- Juvenile literature")))) shouldBe
                        listOf("Alpha Dinosaurs")
                }

                Then("a key is never a pattern") {
                    titles(search(filters = BookSearchFilters(categories = setOf(".*")))).shouldBeEmpty()
                    titles(search(filters = BookSearchFilters(categories = setOf("fiction|science")))).shouldBeEmpty()
                }
            }

            When("the search filters on an author") {
                Then("the name matches exactly, and a book with several authors matches any of them") {
                    titles(search(filters = BookSearchFilters(authors = setOf("Bob Writer")))) shouldContainExactlyInAnyOrder
                        listOf("Beta Fiction", "Gamma Fiction")
                    titles(search(filters = BookSearchFilters(authors = setOf("Bob")))).shouldBeEmpty()
                }
            }

            When("the search filters on publication years") {
                Then("a year range keeps the books published in it, whatever the form of the date") {
                    titles(search(filters = BookSearchFilters(yearFrom = 2000))) shouldContainExactlyInAnyOrder
                        listOf("Alpha Dinosaurs", "Beta Fiction", "Epsilon Buch")
                    titles(search(filters = BookSearchFilters(yearFrom = 1990, yearTo = 1999))) shouldContainExactlyInAnyOrder
                        listOf("Gamma Fiction", "Delta Livre")
                }

                Then("a book with no year, or a year outside the printing era, is in no range") {
                    titles(search(filters = BookSearchFilters(yearTo = 1999))) shouldContainExactlyInAnyOrder
                        listOf("Gamma Fiction", "Delta Livre")
                    titles(search(filters = BookSearchFilters(yearFrom = 1, yearTo = 9999)))
                        .size shouldBe allBooks.size - 2
                }
            }

            When("filters of different kinds are combined") {
                Then("all of them must match") {
                    titles(
                        search(filters = BookSearchFilters(languages = setOf("en"), categories = setOf("fiction"))),
                    ) shouldContainExactlyInAnyOrder listOf("Beta Fiction", "Gamma Fiction")
                    titles(
                        search(
                            filters = BookSearchFilters(languages = setOf("en"), yearFrom = 2000),
                            source = BookSourceFilter.ScrapedOnly,
                        ),
                    ) shouldContainExactlyInAnyOrder listOf("Alpha Dinosaurs", "Beta Fiction")
                }

                Then("a filter applies to a text search too") {
                    titles(search(term = "Fiction", filters = BookSearchFilters(languages = setOf("en")))) shouldContainExactlyInAnyOrder
                        listOf("Beta Fiction", "Gamma Fiction")
                }

                Then("the total counts the filtered books, not all of them") {
                    val result = repository.findBooksBySearchTerm(
                        search(filters = BookSearchFilters(languages = setOf("en")), pageSize = 2),
                    ) as BookResult
                    result.totalCount shouldBe 3
                    result.totalPages shouldBe 2
                    result.books.size shouldBe 2
                }
            }
        }

        Given("a listing without a search term") {
            val everything = suspend { (repository.findBooksBySearchTerm(search()) as BookResult).books.map { it.id } }

            When("it is read page by page with the cursor") {
                Then("the pages follow each other in id order, with no repeat and no gap, and the last has no cursor") {
                    val expected = everything()
                    val seen = mutableListOf<String>()
                    var cursor: String? = null
                    var pages = 0
                    do {
                        val page = repository.findBooksBySearchTerm(search(afterId = cursor, pageSize = PAGE_SIZE)) as BookResult
                        seen += page.books.map { it.id }
                        cursor = page.nextCursor
                        page.totalCount shouldBe allBooks.size.toLong()
                        page.hasNext shouldBe (cursor != null)
                        pages++
                    } while (cursor != null)

                    seen shouldBe expected
                    pages shouldBe 3
                }

                Then("the cursor of a page is the last book it lists") {
                    val first = repository.findBooksBySearchTerm(search(pageSize = PAGE_SIZE)) as BookResult
                    first.nextCursor shouldBe first.books.last().id
                    first.hasPrevious shouldBe false
                    val second = repository.findBooksBySearchTerm(search(afterId = first.nextCursor, pageSize = PAGE_SIZE)) as BookResult
                    second.hasPrevious shouldBe true
                }
            }

            When("the cursor is not an id") {
                Then("it is ignored and the listing starts at the beginning") {
                    val result = repository.findBooksBySearchTerm(search(afterId = "not-an-id", pageSize = PAGE_SIZE)) as BookResult
                    result.books.map { it.id } shouldBe everything().take(PAGE_SIZE)
                }
            }

            When("the listing is read by offset") {
                Then("it follows the same order and offers a cursor to continue") {
                    val page1 = repository.findBooksBySearchTerm(
                        BookSearchQuery("", page = 1, pageSize = PAGE_SIZE),
                    ) as BookResult
                    page1.books.map { it.id } shouldBe everything().drop(PAGE_SIZE).take(PAGE_SIZE)
                    page1.nextCursor shouldBe page1.books.last().id
                }
            }

            When("the cursor is read with filters") {
                Then("it continues inside the filtered books") {
                    val filters = BookSearchFilters(categories = setOf("fiction"))
                    val first = repository.findBooksBySearchTerm(search(filters = filters, pageSize = 2)) as BookResult
                    val second = repository.findBooksBySearchTerm(
                        search(filters = filters, afterId = first.nextCursor, pageSize = 2),
                    ) as BookResult
                    (first.books + second.books).map { it.title } shouldContainExactlyInAnyOrder
                        listOf("Beta Fiction", "Gamma Fiction", "Delta Livre", "Eta Defect")
                    second.nextCursor.shouldBeNull()
                }
            }
        }

        Given("a search of several words") {
            When("the words are plain") {
                Then("a book must have every one of them, not any one") {
                    titles(search(term = "Beta Fiction")) shouldBe listOf("Beta Fiction")
                    titles(search(term = "Fiction Beta")) shouldBe listOf("Beta Fiction")
                    titles(search(term = "Fiction Dinosaurs")).shouldBeEmpty()
                }

                Then("the words may be in different fields: a title word and a category word") {
                    titles(search(term = "Gamma Mystery")) shouldBe listOf("Gamma Fiction")
                    titles(search(term = "Dinosaurs Science")) shouldBe listOf("Alpha Dinosaurs")
                }
            }

            When("a common word is among them") {
                Then("it is not required") {
                    titles(search(term = "fiction and mystery")) shouldBe listOf("Gamma Fiction")
                    titles(search(term = "the Alpha of Dinosaurs")) shouldBe listOf("Alpha Dinosaurs")
                }
            }

            When("the words are in quotes") {
                Then("they are read as a phrase, in that order") {
                    titles(search(term = "\"Beta Fiction\"")) shouldBe listOf("Beta Fiction")
                    titles(search(term = "\"Fiction Beta\"")).shouldBeEmpty()
                }
            }

            When("a word is excluded with a dash") {
                Then("the books that have it are left out") {
                    titles(search(term = "Fiction -Gamma")) shouldContainExactlyInAnyOrder
                        listOf("Beta Fiction", "Delta Livre", "Eta Defect")
                }
            }

            When("the term could break a query") {
                Then("it never fails: it finds nothing, or what the words in it find") {
                    titles(search(term = "\"")).shouldBeEmpty()
                    titles(search(term = "\\")).shouldBeEmpty()
                    titles(search(term = "& - \"\"")).shouldBeEmpty()
                    // a lone backslash is dropped; the words and the exclusion around it still work
                    titles(search(term = "Beta -Gamma \\ Fiction")) shouldBe listOf("Beta Fiction")
                    // an unclosed quote makes the rest one phrase: no book has "Gamma Fiction" and "Beta", and it does not fail
                    titles(search(term = "Beta\" -Gamma \\ Fiction")).shouldBeEmpty()
                }
            }

            When("the term is an ISBN") {
                Then("the book is found by it, as before") {
                    titles(search(term = "1000000003")) shouldBe listOf("Gamma Fiction")
                }
            }

            When("the facets are asked for the same words") {
                Then("they describe the same books as the results") {
                    val narrow = facetsOf(search(term = "Beta Fiction"))
                    narrow.languages shouldBe listOf(FacetBucket("en", 1))
                    narrow.authors shouldBe listOf(FacetBucket("Ann Author", 1), FacetBucket("Bob Writer", 1))
                    facetsOf(search(term = "Fiction Dinosaurs")) shouldBe
                        BookFacets(emptyList(), emptyList(), emptyList(), emptyList())
                }
            }
        }

        Given("a text search") {
            When("it is paged") {
                Then("there is no cursor, because the order is the text score") {
                    val result = repository.findBooksBySearchTerm(search(term = "Fiction", pageSize = 2)) as BookResult
                    result.nextCursor.shouldBeNull()
                    result.hasNext shouldBe true
                }
            }
        }

        Given("the facets of all the books") {
            When("they are computed with no filter") {
                val all = facetsOf(search())

                Then("the spellings of a language are one language, and an unknown language is not offered") {
                    all.languages shouldBe listOf(
                        FacetBucket("en", 3),
                        FacetBucket("de", 1),
                        FacetBucket("fr", 1),
                    )
                }

                Then("books are counted by decade, oldest first, and a defect year is not a decade") {
                    all.decades shouldBe listOf(
                        FacetBucket("1990", 2, label = "1990s"),
                        FacetBucket("2000", 2, label = "2000s"),
                        FacetBucket("2010", 1, label = "2010s"),
                    )
                }

                Then("categories merge spellings, fold the compound forms into their heading, and count books once") {
                    all.categories shouldBe listOf(
                        FacetBucket("fiction", 4, label = "Fiction"),
                        FacetBucket("science", 2, label = "Science"),
                        FacetBucket("dinosaurs", 1, label = "Dinosaurs"),
                        FacetBucket("mystery", 1, label = "Mystery"),
                    )
                }

                Then("authors are counted per book, even when a book lists one twice, most common first") {
                    all.authors shouldBe listOf(
                        FacetBucket("Ann Author", 4),
                        FacetBucket("Bob Writer", 2),
                        FacetBucket("Claire Auteur", 1),
                        FacetBucket("Dieter Autor", 1),
                    )
                }
            }

            When("they are computed for a text search") {
                val fiction = facetsOf(search(term = "Fiction"))

                Then("they count only the books that match it") {
                    fiction.languages shouldBe listOf(FacetBucket("en", 2), FacetBucket("fr", 1))
                    fiction.authors.first() shouldBe FacetBucket("Ann Author", 2)
                    fiction.decades.map { it.value } shouldBe listOf("1990", "2000")
                }
            }

            When("they are computed for a source") {
                Then("they count only the books of that source") {
                    facetsOf(search(source = BookSourceFilter.ApiOnly)).languages shouldBe listOf(FacetBucket("en", 1))
                }
            }

            When("a language is chosen") {
                val chosen = facetsOf(search(filters = BookSearchFilters(languages = setOf("en"))))

                Then("the language facet still offers the other languages, with the counts they would give") {
                    chosen.languages shouldBe listOf(FacetBucket("en", 3), FacetBucket("de", 1), FacetBucket("fr", 1))
                }

                Then("the other facets count only the books in that language") {
                    chosen.decades shouldBe listOf(
                        FacetBucket("1990", 1, label = "1990s"),
                        FacetBucket("2000", 2, label = "2000s"),
                    )
                    chosen.categories.first() shouldBe FacetBucket("fiction", 2, label = "Fiction")
                    chosen.authors.map { it.value } shouldContainExactlyInAnyOrder listOf("Ann Author", "Bob Writer")
                }
            }

            When("a decade and a category are chosen") {
                val chosen = facetsOf(
                    search(filters = BookSearchFilters(categories = setOf("fiction"), yearFrom = 1990, yearTo = 1999)),
                )

                Then("each facet ignores its own filter and applies the other") {
                    chosen.decades shouldBe listOf(
                        FacetBucket("1990", 2, label = "1990s"),
                        FacetBucket("2000", 1, label = "2000s"),
                    )
                    chosen.categories.map { it.value } shouldContainExactlyInAnyOrder listOf("fiction", "mystery")
                    chosen.languages shouldBe listOf(FacetBucket("en", 1), FacetBucket("fr", 1))
                }
            }

            When("the search matches nothing") {
                Then("every facet is empty") {
                    val none = facetsOf(search(term = "Nonexistentword"))
                    none shouldBe BookFacets(emptyList(), emptyList(), emptyList(), emptyList())
                }
            }
        }

        Given("a publication date in every form the sources write") {
            val dates = listOf(
                "2004", "2004-05-01", "1998-12", "2014-03-13T00:00:00+01:00", " 1999 ", "Feb 1, 2004", "Dec 31, 1987",
                "1111", "9999", "1450", "2100", "unknown", "", "c. 99",
            )

            When("the database reads the year with the same pattern as the domain") {
                Then("both give the same year for each form") {
                    val scratch = database.getCollection<Document>("year-parity")
                    scratch.deleteMany(Document())
                    scratch.insertMany(dates.mapIndexed { index, date -> Document("_id", index).append("publishedDate", date) })
                    // A date that is missing, and one that is not text, must be read as no date, never fail the query.
                    scratch.insertMany(listOf(Document("_id", dates.size), Document("_id", dates.size + 1).append("publishedDate", 2004)))

                    val years = scratch.aggregate<Document>(
                        listOf(Aggregates.project(Projections.computed("year", PUBLISHED_YEAR_EXPRESSION))),
                    ).toList().mapNotNull { row -> (row["_id"] as? Int)?.let { id -> id to (row["year"] as? Int) } }.toMap()

                    dates.forEachIndexed { index, date ->
                        years[index]?.takeIf { it in MIN_PUBLICATION_YEAR..MAX_PUBLICATION_YEAR } shouldBe publishedYearOrNull(date)
                    }
                    years[dates.size].shouldBeNull()
                    years[dates.size + 1].shouldBeNull()
                }
            }
        }

        Given("a result of the repository") {
            When("the query has no filter and no cursor") {
                Then("it is a book result, as it was before filters existed") {
                    repository.findBooksBySearchTerm(BookSearchQuery("", 0, BIG_PAGE)).shouldBeInstanceOf<BookResult>()
                }
            }
        }
    }

    private companion object {
        const val MONGO_PORT = 27017
    }
}
