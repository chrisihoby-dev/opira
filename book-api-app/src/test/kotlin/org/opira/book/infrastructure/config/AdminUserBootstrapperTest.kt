package org.opira.book.infrastructure.config

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.book.email
import org.opira.bookapi.infrastructure.config.AdminBootstrapConfig
import org.opira.bookapi.infrastructure.config.AdminUserBootstrapper
import org.opira.user.domain.core.BootstrapAdminAlreadyExists
import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminCreated
import org.opira.user.domain.core.BootstrapAdminCreatedWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminError
import org.opira.user.domain.core.BootstrapAdminExistsWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminRefused
import org.opira.user.domain.core.BootstrapAdminSkipped

class AdminUserBootstrapperTest : BehaviorSpec({

    Given("an AdminUserBootstrapper") {

        When("invoked with config") {
            var capturedCommand: BootstrapAdminCommand? = null

            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(
                    email = "admin@opira.org",
                    password = "secretPassword",
                    username = "superadmin"
                ),
                bootstrapAdminUseCase = { command ->
                    capturedCommand = command
                    BootstrapAdminCreated(
                        userId = "admin-1",
                        email = email(command.email),
                        username = command.username
                    )
                }
            )

            Then("it should correctly map config to BootstrapAdminCommand and delegate to usecase") {
                capturedCommand shouldBe BootstrapAdminCommand(
                    email = "admin@opira.org",
                    password = "secretPassword",
                    username = "superadmin"
                )
                response.shouldBeInstanceOf<BootstrapAdminCreated> {
                    it.userId shouldBe "admin-1"
                    it.email shouldBe email("admin@opira.org")
                    it.username shouldBe "superadmin"
                }
            }
        }

        When("usecase returns BootstrapAdminCreatedWithoutAuthAccount") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "admin@opira.org", password = "pw", username = "admin"),
                bootstrapAdminUseCase = {
                    BootstrapAdminCreatedWithoutAuthAccount(
                        userId = "admin-local-admin",
                        email = email(it.email),
                        username = it.username,
                        reason = "Connection refused"
                    )
                }
            )

            Then("it should hand the response back, so the caller can tell the admin has no auth account") {
                response.shouldBeInstanceOf<BootstrapAdminCreatedWithoutAuthAccount> {
                    it.userId shouldBe "admin-local-admin"
                    it.reason shouldBe "Connection refused"
                }
            }
        }

        When("usecase returns BootstrapAdminExistsWithoutAuthAccount") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "admin@opira.org", password = "pw", username = "admin"),
                bootstrapAdminUseCase = { BootstrapAdminExistsWithoutAuthAccount(email = email(it.email), userId = "old-auth-id") }
            )

            Then("it should hand the response back, so the caller can tell nobody can log in as the admin") {
                response.shouldBeInstanceOf<BootstrapAdminExistsWithoutAuthAccount> {
                    it.email shouldBe email("admin@opira.org")
                    it.userId shouldBe "old-auth-id"
                }
            }
        }

        When("usecase returns BootstrapAdminAlreadyExists") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "admin@opira.org", password = "secretPassword"),
                bootstrapAdminUseCase = { BootstrapAdminAlreadyExists(email(it.email)) }
            )

            Then("it should return BootstrapAdminAlreadyExists") {
                response.shouldBeInstanceOf<BootstrapAdminAlreadyExists> {
                    it.email shouldBe email("admin@opira.org")
                }
            }
        }

        When("usecase returns BootstrapAdminRefused") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "admin@opira.org", password = "secretPassword"),
                bootstrapAdminUseCase = { BootstrapAdminRefused(email = email(it.email), username = it.username) }
            )

            Then("it should hand the response back, so the caller can tell no admin was created") {
                response shouldBe BootstrapAdminRefused(email = email("admin@opira.org"), username = "admin")
            }
        }

        When("usecase returns BootstrapAdminSkipped") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "", password = ""),
                bootstrapAdminUseCase = { BootstrapAdminSkipped }
            )

            Then("it should return BootstrapAdminSkipped") {
                response shouldBe BootstrapAdminSkipped
            }
        }

        When("usecase returns BootstrapAdminError") {
            val response = AdminUserBootstrapper.bootstrap(
                config = AdminBootstrapConfig(email = "admin@opira.org", password = "secretPassword"),
                bootstrapAdminUseCase = { BootstrapAdminError("Failed to persist admin") }
            )

            Then("it should return BootstrapAdminError") {
                response.shouldBeInstanceOf<BootstrapAdminError> {
                    it.message shouldBe "Failed to persist admin"
                }
            }
        }
    }
})
