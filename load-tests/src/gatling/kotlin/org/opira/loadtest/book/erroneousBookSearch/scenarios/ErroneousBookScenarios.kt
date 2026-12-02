package org.opira.loadtest.book.erroneousBookSearch.scenarios

import io.gatling.javaapi.core.ChainBuilder
import io.gatling.javaapi.core.CoreDsl.doIf
import io.gatling.javaapi.core.CoreDsl.exec
import io.gatling.javaapi.core.CoreDsl.jsonPath
import io.gatling.javaapi.core.CoreDsl.pause
import io.gatling.javaapi.core.CoreDsl.scenario
import io.gatling.javaapi.core.ScenarioBuilder
import io.gatling.javaapi.http.HttpDsl.http
import io.gatling.javaapi.http.HttpDsl.status
import org.opira.loadtest.book.erroneousBookSearch.feed.ErroneousBookFeeders
import java.time.Duration

private const val HTTP_STATUS_OK = 200
private const val HTTP_STATUS_NOT_FOUND = 404
private const val PAUSE_MIN_MILLIS = 100L
private const val PAUSE_MAX_MILLIS = 400L

object ErroneousBookScenarios {

    private val searchErroneousBooksChain: ChainBuilder =
        exec(
            http("Search Erroneous Books")
                .get("/search/erroneous-books")
                .queryParam("searchTerm", "#{searchTerm}")
                .queryParam("page", "#{page}")
                .queryParam("pageSize", "#{pageSize}")
                .queryParam("source", "#{source}")
                .check(status().`is`(HTTP_STATUS_OK))
                .check(jsonPath("$.books[0].id").optional().saveAs("firstErroneousBookId"))
        )

    private val getErroneousBookDetailChain: ChainBuilder =
        doIf { session -> session.contains("firstErroneousBookId") }.then(
            exec(
                http("Get Erroneous Book Details")
                    .get("/books/erroneous/#{firstErroneousBookId}")
                    .check(status().`in`(HTTP_STATUS_OK, HTTP_STATUS_NOT_FOUND))
            )
        )

    val browseAndSearchErroneousBooksScenario: ScenarioBuilder =
        scenario("Browse and Search Erroneous Books Scenario")
            .feed(ErroneousBookFeeders.erroneousBookFeeder)
            .exec(searchErroneousBooksChain)
            .pause(Duration.ofMillis(PAUSE_MIN_MILLIS), Duration.ofMillis(PAUSE_MAX_MILLIS))
            .exec(getErroneousBookDetailChain)
}
