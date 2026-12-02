package org.opira.scrapapi.scraper.adapters.inbound.collection.service.dtos

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Instant
import org.opira.book.domain.model.book.scraped.CollectionSession
import org.opira.book.domain.model.book.scraped.CollectionSessionStatus
import org.opira.book.domain.model.book.scraped.DataSource

private const val BUILD = "edbe066a (dirty)"
private const val STARTED_AT_MS = 1_793_779_131_000L

private fun scrapeSession(build: String?) = CollectionSession.WebScrape.SearchSession(
    id = "s-1",
    initiatedBy = "admin",
    searchQuery = "dickens",
    dataSource = DataSource.BOOKS_TO_SCRAPE,
    concurrency = 1,
    delayMs = 0L,
    status = CollectionSessionStatus.PAUSED,
    startedAt = Instant.fromEpochMilliseconds(STARTED_AT_MS),
    endedAt = null,
    totalHarvested = 0,
    totalScraped = 0,
    totalSuccess = 0,
    totalFailure = 0,
    externalErrors = 0,
    build = build,
)

private fun apiSession(build: String?) = CollectionSession.ApiCollection.LabelValueIndexedQuery(
    id = "a-1",
    initiatedBy = "admin",
    searchLabel = "intitle",
    searchValue = "kotlin",
    dataSource = DataSource.GOOGLE_BOOKS,
    concurrency = 1,
    delayMs = 0L,
    status = CollectionSessionStatus.PAUSED,
    startedAt = Instant.fromEpochMilliseconds(STARTED_AT_MS),
    endedAt = null,
    totalHarvested = 0,
    totalScraped = 0,
    totalSuccess = 0,
    totalFailure = 0,
    externalErrors = 0,
    build = build,
)

class SessionRuntimeResponseTest : BehaviorSpec({

    Given("sessions that recorded which build ran them") {
        When("they are mapped to API responses") {
            val scrape = scrapeSession(BUILD).toResponse()
            val api = apiSession(BUILD).toResponse()

            Then("scrape sessions expose the build") {
                scrape.build shouldBe BUILD
            }

            Then("API sessions expose it too") {
                api.build shouldBe BUILD
            }
        }
    }

    Given("sessions created before this was recorded, or on a run where it was unknown") {
        When("they are mapped to API responses") {
            val response = scrapeSession(build = null).toResponse()

            Then("the build is absent rather than invented") {
                response.build shouldBe null
            }
        }
    }
})
