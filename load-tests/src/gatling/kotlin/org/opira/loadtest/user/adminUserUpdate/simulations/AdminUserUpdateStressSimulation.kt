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

private const val MIN_SUCCESS_PERCENTAGE = 95.0
private const val PERCENTILE_95 = 95.0
private const val MAX_STRESS_P95_MS = 2500
private const val STRESS_SEED_USERS_COUNT = 400

class AdminUserUpdateStressSimulation : Simulation() {

    override fun before() {
        LoadTestCleanupHelper.cleanupTestData()
        LoadTestCleanupHelper.seedTestUsers(STRESS_SEED_USERS_COUNT)
    }

    init {
        setUp(
            AdminUserUpdateScenarios.createAdminUserUpdateScenario(STRESS_SEED_USERS_COUNT)
                .injectOpen(
                    rampUsersPerSec(LoadTestConfig.adminLoadUsers.toDouble())
                        .to(LoadTestConfig.adminStressUsers.toDouble())
                        .during(Duration.ofSeconds(LoadTestConfig.rampDurationSeconds)),
                    constantUsersPerSec(LoadTestConfig.adminStressUsers.toDouble())
                        .during(Duration.ofSeconds(LoadTestConfig.stressDurationSeconds))
                )
        )
            .protocols(HttpProtocols.authenticatedAdminHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_STRESS_P95_MS)
            )
    }

    override fun after() {
        LoadTestCleanupHelper.cleanupTestData()
    }
}
