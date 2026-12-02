package org.opira.loadtest.book.bookSearch.simulations

import io.gatling.javaapi.core.CoreDsl.atOnceUsers
import io.gatling.javaapi.core.Simulation
import org.opira.loadtest.book.bookSearch.scenarios.BookSearchScenarios
import org.opira.loadtest.common.assertions.SlaAssertions.percentileLessThan
import org.opira.loadtest.common.assertions.SlaAssertions.successRateGreaterThan
import org.opira.loadtest.common.config.LoadTestConfig
import org.opira.loadtest.common.protocols.HttpProtocols

private const val MIN_SUCCESS_PERCENTAGE = 99.0
private const val PERCENTILE_95 = 95.0
private const val MAX_SMOKE_P95_MS = 2000

class BookSearchSmokeSimulation : Simulation() {

    init {
        setUp(
            BookSearchScenarios.browseAndSearchBooksScenario.injectOpen(
                atOnceUsers(LoadTestConfig.smokeUsers)
            )
        ).protocols(HttpProtocols.defaultHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_SMOKE_P95_MS)
            )
    }
}
