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

private const val MIN_SUCCESS_PERCENTAGE = 99.0
private const val PERCENTILE_95 = 95.0
private const val PERCENTILE_99 = 99.0
private const val MAX_P95_MS = 300
private const val MAX_P99_MS = 800
private const val INITIAL_RAMP_USERS_PER_SEC = 1.0

class BookSearchLoadSimulation : Simulation() {

    init {
        setUp(
            BookSearchScenarios.browseAndSearchBooksScenario.injectOpen(
                rampUsersPerSec(INITIAL_RAMP_USERS_PER_SEC)
                    .to(LoadTestConfig.loadUsers.toDouble())
                    .during(Duration.ofSeconds(LoadTestConfig.rampDurationSeconds)),
                constantUsersPerSec(LoadTestConfig.loadUsers.toDouble())
                    .during(Duration.ofSeconds(LoadTestConfig.loadDurationSeconds))
            )
        ).protocols(HttpProtocols.defaultHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_P95_MS),
                percentileLessThan(PERCENTILE_99, MAX_P99_MS)
            )
    }
}
