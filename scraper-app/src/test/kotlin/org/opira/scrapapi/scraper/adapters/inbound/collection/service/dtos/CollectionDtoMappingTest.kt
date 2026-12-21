package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Instant
import org.opira.book.application.ports.inbound.collection.CollectionTarget
import org.opira.book.application.ports.inbound.collection.DEFAULT_CONCURRENCY
import org.opira.book.application.ports.inbound.collection.DEFAULT_DELAY_MS
import org.opira.book.domain.model.book.scraped.BookInfo.ScrapedBookInfo
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.AccessRefusedError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.BookPageError
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectedBook
import org.opira.book.domain.model.book.scraped.CollectedBookInfos.CollectionProcessError
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionPagedResult
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource

private val STARTED = Instant.parse("2026-03-10T09:08:07Z")
private val ENDED = Instant.parse("2026-03-10T10:11:12Z")

private fun searchSession(
    dataSource: DataSource = DataSource.BOOKS_TO_SCRAPE,
    status: CollectionSessionStatus = CollectionSessionStatus.IN_PROGRESS,
    isHarvestingComplete: Boolean = true,
    endedAt: Instant? = null,
) = CollectionSession.WebScrape.SearchSession(
    id = "s1",
    initiatedBy = "alice",
    searchQuery = "Tremont",
    dataSource = dataSource,
    concurrency = 3,
    delayMs = 250L,
    status = status,
    startedAt = STARTED,
    endedAt = endedAt,
    totalHarvested = 10,
    totalScraped = 8,
    totalSuccess = 6,
    totalFailure = 2,
    externalErrors = 1,
    isHarvestingComplete = isHarvestingComplete,
    pauseReason = null,
    harvestError = null,
)

class CollectionDtoMappingTest : BehaviorSpec({

    Given("the session response mapper") {
        When("a Gutenberg search session that ended is mapped") {
            val response = searchSession(endedAt = ENDED).toResponse()

            Then("identity, counters and settings are carried over") {
                response.id shouldBe "s1"
                response.type shouldBe CollectionTypeDto.SCRAPE
                response.dataSource shouldBe DataSourceDto.BOOKS_TO_SCRAPE
                response.searchText shouldBe "Tremont"
                response.status shouldBe "IN_PROGRESS"
                response.totalHarvested shouldBe 10
                response.totalScraped shouldBe 8
                response.totalSuccess shouldBe 6
                response.totalFailure shouldBe 2
                response.externalErrors shouldBe 1
                response.isHarvestingComplete.shouldBeTrue()
                response.concurrency shouldBe 3
                response.delayMs shouldBe 250L
            }

            Then("times are rendered as UTC date and seconds") {
                response.startedAt shouldBe "2026-03-10 09:08:07 UTC"
                response.endedAt shouldBe "2026-03-10 10:11:12 UTC"
            }

            Then("an in-progress session can be paused but not resumed") {
                response.canPause.shouldBeTrue()
                response.canResume.shouldBeFalse()
            }
        }

        When("a Gutenberg session that has not ended is mapped") {
            val response = searchSession(dataSource = DataSource.BOOKS_TO_SCRAPE).toResponse()

            Then("the data source is Gutenberg and there is no end time") {
                response.dataSource shouldBe DataSourceDto.BOOKS_TO_SCRAPE
                response.endedAt shouldBe null
            }
        }

        When("a paused Gutenberg session is mapped") {
            val response = searchSession(status = CollectionSessionStatus.PAUSED).toResponse()

            Then("it can be resumed but not paused again") {
                response.canResume.shouldBeTrue()
                response.canPause.shouldBeFalse()
            }
        }

        When("each domain source is mapped to the API and back") {
            val roundTrips = DataSource.entries.associateWith { it.toDto().toDomain() }

            Then("every source has an API value of its own and comes back unchanged") {
                roundTrips.forEach { (source, back) -> back shouldBe source }
            }
        }

        When("a Crossref query session is mapped") {
            val response = CollectionSession.ApiCollection.SimpleIndexedQuery(
                id = "c1", initiatedBy = "dana", query = "functional programming", dataSource = DataSource.CROSSREF,
                concurrency = 1, delayMs = 1200L, status = CollectionSessionStatus.IN_PROGRESS,
                startedAt = STARTED, endedAt = null, totalHarvested = 0, totalScraped = 0, totalSuccess = 0,
                totalFailure = 0, externalErrors = 0, isHarvestingComplete = false,
                pauseReason = null, harvestError = null,
            ).toResponse()

            Then("it names Crossref as its source") {
                response.type shouldBe CollectionTypeDto.API
                response.dataSource shouldBe DataSourceDto.CROSSREF
                response.searchText shouldBe "functional programming"
            }
        }

        When("a Google Books label and value session is mapped") {
            val response = CollectionSession.ApiCollection.LabelValueIndexedQuery(
                id = "g1", initiatedBy = "bob", searchLabel = "subject", searchValue = "fiction",
                dataSource = DataSource.GOOGLE_BOOKS, concurrency = 2, delayMs = 1000L,
                status = CollectionSessionStatus.PENDING, startedAt = STARTED, endedAt = null,
                totalHarvested = 0, totalScraped = 0, totalSuccess = 0, totalFailure = 0, externalErrors = 0,
                isHarvestingComplete = false, pauseReason = null, harvestError = null,
            ).toResponse()

            Then("it is an API session carrying the label and value, with no free text") {
                response.type shouldBe CollectionTypeDto.API
                response.dataSource shouldBe DataSourceDto.GOOGLE_BOOKS
                response.searchLabel shouldBe "subject"
                response.searchValue shouldBe "fiction"
                response.searchText shouldBe null
                response.concurrency shouldBe 2
            }
        }

        When("an Open Library query session that failed is mapped") {
            val response = CollectionSession.ApiCollection.SimpleIndexedQuery(
                id = "o1", initiatedBy = "carol", query = "kotlin", dataSource = DataSource.GUTENBERG,
                concurrency = 4, delayMs = 0L, status = CollectionSessionStatus.FAILED,
                startedAt = STARTED, endedAt = ENDED, totalHarvested = 5, totalScraped = 5, totalSuccess = 4,
                totalFailure = 1, externalErrors = 0, isHarvestingComplete = true,
                pauseReason = "paused earlier", harvestError = "boom", build = "abc123 (dirty)",
            ).toResponse()

            Then("it is an API session carrying the query as search text") {
                response.type shouldBe CollectionTypeDto.API
                response.dataSource shouldBe DataSourceDto.GUTENBERG
                response.searchText shouldBe "kotlin"
                response.searchLabel shouldBe null
            }

            Then("the failure details and the build are carried over") {
                response.status shouldBe "FAILED"
                response.pauseReason shouldBe "paused earlier"
                response.harvestError shouldBe "boom"
                response.build shouldBe "abc123 (dirty)"
                response.canPause.shouldBeFalse()
                response.canResume.shouldBeFalse()
            }
        }

        When("a page of sessions is mapped") {
            val paged = CollectionSessionPagedResult(
                items = listOf(searchSession()),
                currentPage = 1,
                pageSize = 5,
                totalCount = 11L,
                totalPages = 3,
                hasNext = true,
                hasPrevious = true,
            ).toPagedResponse()

            Then("the paging metadata and the mapped items are kept") {
                paged.items.map { it.id } shouldContainExactly listOf("s1")
                paged.currentPage shouldBe 1
                paged.pageSize shouldBe 5
                paged.totalCount shouldBe 11L
                paged.totalPages shouldBe 3
                paged.hasNext.shouldBeTrue()
                paged.hasPrevious.shouldBeTrue()
            }
        }
    }

    Given("the scrape item mapper") {
        When("a collected book is mapped") {
            val dto = CollectedBook(
                ScrapedBookInfo(
                    id = "b1", title = "Dune", price = "9.99", cover = "https://img/c.jpg", category = "SF",
                    detailUrl = "https://shop/b1", description = "Spice", isbn = "9780441172719",
                    authors = listOf("Frank Herbert"), publishedDate = "1965", pageCount = 412, language = "en",
                )
            ).toDto()

            Then("every field is carried over to a ScrapedBookDto") {
                dto shouldBe ScrapItemInfoDto.ScrapedBookDto(
                    title = "Dune", price = "9.99", cover = "https://img/c.jpg", category = "SF",
                    detailUrl = "https://shop/b1", description = "Spice", isbn = "9780441172719",
                    authors = listOf("Frank Herbert"), publishedDate = "1965", pageCount = 412, language = "en",
                    id = "b1",
                )
            }
        }

        When("each kind of failure is mapped") {
            val refused = AccessRefusedError("HTTP 403", "https://shop/p/1").toDto()
            val page = BookPageError("empty", "https://shop/p/2").toDto()
            val process = CollectionProcessError("boom").toDto()

            Then("each becomes its matching error DTO with its message and page") {
                refused shouldBe ScrapItemInfoDto.ScrapAccessRefusedErrorDto("HTTP 403", "https://shop/p/1")
                page shouldBe ScrapItemInfoDto.ScrapPageErrorDto("empty", "https://shop/p/2")
                process shouldBe ScrapItemInfoDto.ScrapProcessErrorDto("boom")
            }
        }
    }

    Given("the collection request validation") {
        fun request(
            dataSource: DataSourceDto,
            query: String? = null,
            apiKey: String? = null,
        ) = BooksCollectionRequest(type = CollectionTypeDto.API, dataSource = dataSource, query = query, apiKey = apiKey)

        When("a Google Books request has no query and a blank key") {
            val errors = request(DataSourceDto.GOOGLE_BOOKS, query = " ", apiKey = " ").validate()

            Then("both problems are reported") {
                errors shouldContainExactly listOf(
                    "Google Books query cannot be blank",
                    "Google Books apiKey cannot be blank when provided",
                )
            }
        }

        When("a Google Books request has a query and no key at all") {
            val errors = request(DataSourceDto.GOOGLE_BOOKS, query = "fiction", apiKey = null).validate()

            Then("it is valid") {
                errors.shouldBeEmpty()
            }
        }

        When("a Books to Scrape request has no query") {
            val errors = request(DataSourceDto.BOOKS_TO_SCRAPE).validate()

            Then("it is not validated for a query, since a blank category means the whole catalogue") {
                errors.shouldBeEmpty()
            }
        }

        When("a Gutenberg request has no query") {
            val errors = request(DataSourceDto.GUTENBERG).validate()

            Then("it is rejected, since a blank search would walk the whole Gutenberg catalogue") {
                errors shouldContainExactly listOf("Gutenberg query cannot be blank")
            }
        }
    }

    Given("the conversion of a collection request into a target") {
        When("a Gutenberg request asks for 4 concurrent pages") {
            val target = BooksCollectionRequest(CollectionTypeDto.SCRAPE, DataSourceDto.BOOKS_TO_SCRAPE, searchText = "Dickens", concurrency = 4, delayMs = 50L)
                .toTarget("alice")

            Then("the concurrency is honoured") {
                target.shouldBeInstanceOf<CollectionTarget.WebScrape.SearchSession>().concurrency shouldBe 4
            }

            Then("the search text, source and delay are kept") {
                val session = target.shouldBeInstanceOf<CollectionTarget.WebScrape.SearchSession>()
                session.searchQuery shouldBe "Dickens"
                session.dataSource shouldBe DataSource.BOOKS_TO_SCRAPE
                session.delayMs shouldBe 50L
                session.initiatedBy shouldBe "alice"
            }
        }

        When("a Gutenberg request gives only a query") {
            val target = BooksCollectionRequest(CollectionTypeDto.SCRAPE, DataSourceDto.BOOKS_TO_SCRAPE, query = "dickens")
                .toTarget("bob")

            Then("the query is used as the search text with the default concurrency and delay") {
                val session = target.shouldBeInstanceOf<CollectionTarget.WebScrape.SearchSession>()
                session.dataSource shouldBe DataSource.BOOKS_TO_SCRAPE
                session.searchQuery shouldBe "dickens"
                session.concurrency shouldBe DEFAULT_CONCURRENCY
                session.delayMs shouldBe DEFAULT_DELAY_MS
            }
        }

        When("an Open Library request is converted") {
            val target = BooksCollectionRequest(CollectionTypeDto.API, DataSourceDto.GUTENBERG, query = "kotlin", concurrency = 3, delayMs = 20L)
                .toTarget("carol")

            Then("it becomes a simple indexed query with its own concurrency and delay") {
                val api = target.shouldBeInstanceOf<CollectionTarget.ApiCollection.SimpleIndexedQuery>()
                api.query shouldBe "kotlin"
                api.concurrency shouldBe 3
                api.delayMs shouldBe 20L
            }
        }

        When("a Google Books request asks for too much concurrency and no delay") {
            val target = BooksCollectionRequest(
                CollectionTypeDto.API, DataSourceDto.GOOGLE_BOOKS, query = "fiction", concurrency = 9, delayMs = 0L,
            ).toTarget("dave")

            Then("concurrency is capped and the delay falls back to the safe default, with the default label") {
                val api = target.shouldBeInstanceOf<CollectionTarget.ApiCollection.LabelValueIndexedQuery>()
                api.concurrency shouldBe GOOGLE_BOOKS_MAX_CONCURRENCY
                api.delayMs shouldBe GOOGLE_BOOKS_DEFAULT_DELAY_MS
                api.searchLabel shouldBe "subject"
                api.searchValue shouldBe "fiction"
            }
        }

        When("a Google Books request asks for a short positive delay and a custom label") {
            val target = BooksCollectionRequest(
                CollectionTypeDto.API, DataSourceDto.GOOGLE_BOOKS, label = "author", query = "Herbert", delayMs = 10L,
            ).toTarget("erin")

            Then("the delay is raised to the minimum and the label is kept") {
                val api = target.shouldBeInstanceOf<CollectionTarget.ApiCollection.LabelValueIndexedQuery>()
                api.delayMs shouldBe GOOGLE_BOOKS_MIN_DELAY_MS
                api.searchLabel shouldBe "author"
                api.concurrency shouldBe GOOGLE_BOOKS_DEFAULT_CONCURRENCY
            }
        }
    }

    Given("the resume request for a Google Books session") {
        When("it asks for too much concurrency and a zero delay") {
            val adjusted = ResumeSessionRequest(concurrency = 9, delayMs = 0L).forGoogleBooks()

            Then("concurrency is capped and the delay becomes the safe default") {
                adjusted.concurrency shouldBe GOOGLE_BOOKS_MAX_CONCURRENCY
                adjusted.delayMs shouldBe GOOGLE_BOOKS_DEFAULT_DELAY_MS
            }
        }

        When("it asks for a short positive delay") {
            val adjusted = ResumeSessionRequest(concurrency = 0, delayMs = 10L).forGoogleBooks()

            Then("the delay is raised to the minimum and the concurrency to its floor") {
                adjusted.delayMs shouldBe GOOGLE_BOOKS_MIN_DELAY_MS
                adjusted.concurrency shouldBe GOOGLE_BOOKS_MIN_CONCURRENCY
            }
        }

        When("it states neither value") {
            val adjusted = ResumeSessionRequest().forGoogleBooks()

            Then("both stay unset") {
                adjusted.concurrency shouldBe null
                adjusted.delayMs shouldBe null
            }
        }
    }
})
