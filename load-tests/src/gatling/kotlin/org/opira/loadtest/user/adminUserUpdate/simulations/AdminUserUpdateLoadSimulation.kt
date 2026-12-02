package org.opira.loadtest.user.adminUserUpdate.simulations

import io.gatling.javaapi.core.CoreDsl.constantUsersPerSec
import io.gatling.javaapi.core.CoreDsl.rampUsersPerSec
import io.gatling.javaapi.core.Simulation
import org.opira.loadtest.common.assertions.SlaAssertions.percentileLessThan
import org.opira.loadtest.common.assertions.SlaAssertions.successRateGreaterThan
import org.opira.loadtest.common.cleanup.LoadTestCleanupHelper
import org.opira.loadtest.common.config.LoadTestConfig
import org.opira.loadtest.common.protocols.HttpProtocols
import org.opira.loadtest.user.adminUserUpdate.scenarios.AdminUserUpdateScenarios
import java.time.Duration

private const val MIN_SUCCESS_PERCENTAGE = 99.0
private const val PERCENTILE_95 = 95.0
private const val PERCENTILE_99 = 99.0
private const val MAX_P95_MS = 500
private const val MAX_P99_MS = 1500
private const val INITIAL_RAMP_USERS_PER_SEC = 1.0
private const val LOAD_SEED_USERS_COUNT = 100

class AdminUserUpdateLoadSimulation : Simulation() {

    override fun before() {
        LoadTestCleanupHelper.cleanupTestData()
        LoadTestCleanupHelper.seedTestUsers(LOAD_SEED_USERS_COUNT)
    }

    init {
        setUp(
            AdminUserUpdateScenarios.createAdminUserUpdateScenario(LOAD_SEED_USERS_COUNT)
                .injectOpen(
                    rampUsersPerSec(INITIAL_RAMP_USERS_PER_SEC)
                        .to(LoadTestConfig.adminLoadUsers.toDouble())
                        .during(Duration.ofSeconds(LoadTestConfig.rampDurationSeconds)),
                    constantUsersPerSec(LoadTestConfig.adminLoadUsers.toDouble())
                        .during(Duration.ofSeconds(LoadTestConfig.loadDurationSeconds))
                )
        )
            .protocols(HttpProtocols.authenticatedAdminHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_P95_MS),
                percentileLessThan(PERCENTILE_99, MAX_P99_MS)
            )
    }

    override fun after() {
        LoadTestCleanupHelper.cleanupTestData()
    }
}
