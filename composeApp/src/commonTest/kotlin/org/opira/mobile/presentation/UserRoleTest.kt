package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import org.opira.user.domain.core.User

class UserRoleTest : BehaviorSpec({
    Given("the roles of a session") {
        listOf(
            listOf("admin", "user") to "Admin",
            listOf("user", "admin") to "Admin",
            listOf("user") to "Member",
            emptyList<String>() to "Member",
        ).forEach { (roles, label) ->
            Then("$roles are shown as $label") {
                User(roles = roles).roleLabel() shouldBe label
            }
        }
    }
})
