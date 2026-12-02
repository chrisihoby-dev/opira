package org.opira.loadtest.book.bookSearch.scenarios

import io.gatling.javaapi.core.ChainBuilder
import io.gatling.javaapi.core.CoreDsl.doIf
import io.gatling.javaapi.core.CoreDsl.exec
import io.gatling.javaapi.core.CoreDsl.jsonPath
import io.gatling.javaapi.core.CoreDsl.scenario
import io.gatling.javaapi.core.ScenarioBuilder
import io.gatling.javaapi.http.HttpDsl.http
import io.gatling.javaapi.http.HttpDsl.status
import org.opira.loadtest.book.bookSearch.feed.BookSearchFeeders
import java.time.Duration

private const val HTTP_STATUS_OK = 200
private const val HTTP_STATUS_NOT_FOUND = 404
private const val PAUSE_MIN_MILLIS = 100L
private const val PAUSE_MAX_MILLIS = 400L

object BookSearchScenarios {

    private val searchBooksChain: ChainBuilder =
        exec(
            http("Search Books")
                .get("/search/books")
                .queryParam("searchTerm", "#{searchTerm}")
                .queryParam("page", "#{page}")
                .queryParam("pageSize", "#{pageSize}")
                .queryParam("source", "#{source}")
                .check(status().`is`(HTTP_STATUS_OK))
                .check(jsonPath("$.books[0].id").optional().saveAs("firstBookId"))
        )

    private val getBookDetailChain: ChainBuilder =
        doIf { session -> session.contains("firstBookId") }.then(
            exec(
                http("Get Book Details")
                    .get("/books/#{firstBookId}")
                    .check(status().`in`(HTTP_STATUS_OK, HTTP_STATUS_NOT_FOUND))
            )
        )

    val browseAndSearchBooksScenario: ScenarioBuilder =
        scenario("Browse and Search Books Scenario")
            .feed(BookSearchFeeders.bookSearchFeeder)
            .exec(searchBooksChain)
            .pause(Duration.ofMillis(PAUSE_MIN_MILLIS), Duration.ofMillis(PAUSE_MAX_MILLIS))
            .exec(getBookDetailChain)
}
