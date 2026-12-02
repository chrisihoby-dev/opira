package org.opira.loadtest.user.adminUserUpdate.simulations

import io.gatling.javaapi.core.CoreDsl.atOnceUsers
import io.gatling.javaapi.core.Simulation
import org.opira.loadtest.common.assertions.SlaAssertions.percentileLessThan
import org.opira.loadtest.common.assertions.SlaAssertions.successRateGreaterThan
import org.opira.loadtest.common.cleanup.LoadTestCleanupHelper
import org.opira.loadtest.common.config.LoadTestConfig
import org.opira.loadtest.common.protocols.HttpProtocols
import org.opira.loadtest.user.adminUserUpdate.scenarios.AdminUserUpdateScenarios

private const val MIN_SUCCESS_PERCENTAGE = 99.0
private const val PERCENTILE_95 = 95.0
private const val MAX_SMOKE_P95_MS = 2000
private const val SMOKE_SEED_USERS_COUNT = 5

class AdminUserUpdateSmokeSimulation : Simulation() {

    override fun before() {
        LoadTestCleanupHelper.cleanupTestData()
        LoadTestCleanupHelper.seedTestUsers(SMOKE_SEED_USERS_COUNT)
    }

    init {
        setUp(
            AdminUserUpdateScenarios.createAdminUserUpdateScenario(SMOKE_SEED_USERS_COUNT)
                .injectOpen(atOnceUsers(LoadTestConfig.smokeUsers))
        )
            .protocols(HttpProtocols.authenticatedAdminHttpProtocol())
            .assertions(
                successRateGreaterThan(MIN_SUCCESS_PERCENTAGE),
                percentileLessThan(PERCENTILE_95, MAX_SMOKE_P95_MS)
            )
    }

    override fun after() {
        LoadTestCleanupHelper.cleanupTestData()
    }
}
