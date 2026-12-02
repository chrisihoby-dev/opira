package org.opira.loadtest.book.bookSearch.simulations

import io.gatling.javaapi.core.CoreDsl.constantUsersPerSec
import io.gatling.javaapi.core.CoreDsl.rampUsersPerSec
import io.gatling.javaapi.core.Simulation
import org.opira.loadtest.book.bookSearch.scenarios.BookSearchScenarios
import org.opira.loadtest.common.assertions.SlaAssertions.percentileLessThan
import org.opira.loadtest.common.assertions.SlaAssertions.successRateGreaterThan
import org.opira.loadtest.common.config.LoadTestConfig
import org.opira.loadtest.common.protocols.HttpProtocols
import java.time.Duration

private const val MIN_SUCCESS_PERCENTAGE = 95.0
private const val PERCENTILE_95 = 95.0
private const val MAX_STRESS_P95_MS = 1000

class BookSearchStressSimulation : Simulation() {

    init {
        setUp(
            BookSearchScenarios.browseAndSearchBooksScenario.injectOpen(
                rampUsersPerSec(LoadTestConfig.loadUsers.toDouble())
                    .to(LoadTestConfig.stressUsers.toDouble())
                    .during(Duration.ofSeconds(LoadTestConfig.rampDurationSeconds)),
                constantUsersPerSec(LoadTestConfig.stressUsers.toDouble())
                    .during(Duration.ofSeconds(LoadTestConfig.stressDurationSeconds))
            )
        ).protocols(HttpProtocols.defaultHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_STRESS_P95_MS)
            )
    }
}
