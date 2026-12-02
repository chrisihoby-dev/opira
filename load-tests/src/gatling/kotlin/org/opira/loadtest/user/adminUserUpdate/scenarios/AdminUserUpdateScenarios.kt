package org.opira.loadtest.user.adminUserUpdate.scenarios

import io.gatling.javaapi.core.ChainBuilder
import io.gatling.javaapi.core.CoreDsl.exec
import io.gatling.javaapi.core.CoreDsl.scenario
import io.gatling.javaapi.core.CoreDsl.StringBody
import io.gatling.javaapi.core.ScenarioBuilder
import io.gatling.javaapi.http.HttpDsl.http
import io.gatling.javaapi.http.HttpDsl.status
import org.opira.loadtest.user.adminUserUpdate.feed.AdminUserUpdateFeeders

private const val HTTP_STATUS_OK = 200

object AdminUserUpdateScenarios {

    private val updateUserChain: ChainBuilder =
        exec(
            http("Admin Update User Details")
                .put("/admin/users/#{userId}")
                .body(
                    StringBody(
                        """
                        {
                          "username": "#{updateUsername}",
                          "email": "#{updateEmail}",
                          "firstName": "#{updateFirstName}",
                          "lastName": "#{updateLastName}",
                          "phoneNumber": "#{updatePhone}",
                          "address": "#{updateAddress}",
                          "picture": "#{updatePicture}",
                          "roles": #{updateRoles}
                        }
                        """.trimIndent()
                    )
                )
                .check(status().`is`(HTTP_STATUS_OK))
        )

    fun createAdminUserUpdateScenario(poolSize: Int): ScenarioBuilder =
        scenario("Direct Admin User Update Scenario")
            .feed(AdminUserUpdateFeeders.createAdminUserUpdateFeeder(poolSize))
            .exec(updateUserChain)
}
