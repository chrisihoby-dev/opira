package org.opira.user.application.usecase.auth

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.auth.AuthAccountChecker
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.UserByEmailFinder
import org.opira.user.application.ports.outbound.auth.UserByUsernameFinder
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.domain.core.ADMIN_ROLE
import org.opira.user.domain.core.BootstrapAdminAlreadyExists
import org.opira.user.domain.core.BootstrapAdminCommand
import org.opira.user.domain.core.BootstrapAdminCreated
import org.opira.user.domain.core.BootstrapAdminCreatedWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminError
import org.opira.user.domain.core.BootstrapAdminExistsWithoutAuthAccount
import org.opira.user.domain.core.BootstrapAdminRefused
import org.opira.user.domain.core.BootstrapAdminSkipped
import org.opira.user.domain.core.DEFAULT_USER_ROLE
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserSaved
import org.opira.user.domain.core.email

class BootstrapAdminTest : BehaviorSpec({

    suspend fun executeBootstrap(
        emailFinder: UserByEmailFinder = UserByEmailFinder { null },
        usernameFinder: UserByUsernameFinder = UserByUsernameFinder { null },
        userSaver: UserSaver = UserSaver { UserSaved },
        signupHandler: SignupHandler = SignupHandler { email, _, _, _ -> SignupSuccess("mock-uid", email) },
        accountChecker: AuthAccountChecker = AuthAccountChecker { true },
        command: BootstrapAdminCommand
    ) = bootstrapAdmin(
        findUserByEmail = emailFinder,
        findUserByUsername = usernameFinder,
        saveUser = userSaver,
        signUpAuth = signupHandler,
        authAccountExists = accountChecker,
        command = command
    )

    val ordinaryUser = User(
        email = email("boss@company.example"),
        username = "boss",
        userId = "user-123",
        roles = listOf(DEFAULT_USER_ROLE)
    )

    Given("an admin bootstrap request") {

        When("email or password is blank") {
            var saveCalled = false

            val result = executeBootstrap(
                userSaver = {
                    saveCalled = true
                    UserSaved
                },
                command = BootstrapAdminCommand(email = "", password = "")
            )

            Then("it should return BootstrapAdminSkipped without invoking saveUser") {
                result shouldBe BootstrapAdminSkipped
                saveCalled shouldBe false
            }
        }

        When("an admin user already exists with the admin role") {
            var saveCalled = false
            val existingAdmin = User(
                email = email("admin@opira.org"),
                username = "admin",
                userId = "existing-admin-id",
                roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
            )

            val result = executeBootstrap(
                emailFinder = { existingAdmin },
                usernameFinder = { existingAdmin },
                userSaver = {
                    saveCalled = true
                    UserSaved
                },
                command = BootstrapAdminCommand(
                    email = "admin@opira.org",
                    password = "AdminPassword123!",
                    username = "admin"
                )
            )

            Then("it should return BootstrapAdminAlreadyExists and not invoke saveUser") {
                result.shouldBeInstanceOf<BootstrapAdminAlreadyExists> {
                    it.email shouldBe email("admin@opira.org")
                }
                saveCalled shouldBe false
            }
        }

        When("an admin exists in the database but the auth server has no account with its id") {
            var checkedId: String? = null
            val existingAdmin = User(
                email = email("admin@opira.org"),
                username = "admin",
                userId = "old-auth-id",
                roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
            )

            val result = executeBootstrap(
                emailFinder = { existingAdmin },
                accountChecker = { id ->
                    checkedId = id
                    false
                },
                command = BootstrapAdminCommand(email = "admin@opira.org", password = "AdminPassword123!")
            )

            Then("it asks about the stored id and says nobody can log in, instead of reporting the bootstrap complete") {
                checkedId shouldBe "old-auth-id"
                result.shouldBeInstanceOf<BootstrapAdminExistsWithoutAuthAccount> {
                    it.email shouldBe email("admin@opira.org")
                    it.userId shouldBe "old-auth-id"
                }
            }
        }

        When("an admin exists and the auth server cannot tell whether its account exists") {
            val existingAdmin = User(
                email = email("admin@opira.org"),
                username = "admin",
                userId = "existing-admin-id",
                roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
            )

            val result = executeBootstrap(
                emailFinder = { existingAdmin },
                accountChecker = { null },
                command = BootstrapAdminCommand(email = "admin@opira.org", password = "AdminPassword123!")
            )

            Then("a failed check raises no false alarm: the admin still counts as existing") {
                result.shouldBeInstanceOf<BootstrapAdminAlreadyExists> {
                    it.email shouldBe email("admin@opira.org")
                }
            }
        }

        When("an admin exists with a local id this use case made up") {
            var checkerCalled = false
            val localAdmin = User(
                email = email("admin@opira.org"),
                username = "admin",
                userId = "admin-local-admin",
                roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
            )

            val result = executeBootstrap(
                emailFinder = { localAdmin },
                accountChecker = {
                    checkerCalled = true
                    true
                },
                command = BootstrapAdminCommand(email = "admin@opira.org", password = "AdminPassword123!")
            )

            Then("it knows the admin has no account without asking the auth server") {
                checkerCalled shouldBe false
                result.shouldBeInstanceOf<BootstrapAdminExistsWithoutAuthAccount> {
                    it.userId shouldBe "admin-local-admin"
                }
            }
        }

        When("the admin found has another email than the configured one") {
            val renamedAdmin = User(
                email = email("new-address@opira.org"),
                username = "admin",
                userId = "existing-admin-id",
                roles = listOf(ADMIN_ROLE, DEFAULT_USER_ROLE)
            )

            val result = executeBootstrap(
                usernameFinder = { renamedAdmin },
                command = BootstrapAdminCommand(email = "admin@opira.org", password = "AdminPassword123!")
            )

            Then("the admin still counts as existing, under the email it really has") {
                result shouldBe BootstrapAdminAlreadyExists(email = email("new-address@opira.org"))
            }
        }

        When("an account that is not an admin already has the configured email") {
            val writes = mutableListOf<String>()

            val result = executeBootstrap(
                emailFinder = { ordinaryUser },
                userSaver = {
                    writes += "save"
                    UserSaved
                },
                signupHandler = { email, _, _, _ ->
                    writes += "sign up"
                    SignupSuccess("new-id", email)
                },
                command = BootstrapAdminCommand(
                    email = "boss@company.example",
                    password = "AdminPassword123!",
                    username = "admin"
                )
            )

            Then("it is refused and nothing is written: having the email does not prove who signed up with it") {
                result shouldBe BootstrapAdminRefused(email = email("boss@company.example"), username = "admin")
                writes.shouldBeEmpty()
            }
        }

        When("an account that is not an admin already has the configured username, under another email") {
            val writes = mutableListOf<String>()

            val result = executeBootstrap(
                usernameFinder = { ordinaryUser },
                userSaver = {
                    writes += "save"
                    UserSaved
                },
                signupHandler = { email, _, _, _ ->
                    writes += "sign up"
                    SignupSuccess("new-id", email)
                },
                command = BootstrapAdminCommand(
                    email = "admin@opira.org",
                    password = "AdminPassword123!",
                    username = "boss"
                )
            )

            Then("it is refused and nothing is written, not even an account on the auth server") {
                result shouldBe BootstrapAdminRefused(email = email("admin@opira.org"), username = "boss")
                writes.shouldBeEmpty()
            }
        }

        When("no user exists and external signup succeeds") {
            var savedUser: UserEntity? = null

            val result = executeBootstrap(
                emailFinder = { null },
                usernameFinder = { null },
                userSaver = {
                    savedUser = it
                    UserSaved
                },
                signupHandler = { email, _, _, _ -> SignupSuccess("supabase-admin-id", email) },
                command = BootstrapAdminCommand(
                    email = "newadmin@opira.org",
                    password = "AdminPassword123!",
                    username = "newadmin"
                )
            )

            Then("it should return BootstrapAdminCreated with external auth userId") {
                result.shouldBeInstanceOf<BootstrapAdminCreated> {
                    it.userId shouldBe "supabase-admin-id"
                    it.email shouldBe email("newadmin@opira.org")
                    it.username shouldBe "newadmin"
                }
                val user = checkNotNull(savedUser)
                user.userId shouldBe "supabase-admin-id"
                user.email shouldBe email("newadmin@opira.org")
                user.roles shouldContain ADMIN_ROLE
                user.roles shouldContain DEFAULT_USER_ROLE
            }
        }

        When("no user exists and external signup fails") {
            var savedUser: UserEntity? = null

            val result = executeBootstrap(
                emailFinder = { null },
                usernameFinder = { null },
                userSaver = {
                    savedUser = it
                    UserSaved
                },
                signupHandler = { _, _, _, _ -> SignupError(listOf("Supabase unreachable")) },
                command = BootstrapAdminCommand(
                    email = "offlineadmin@opira.org",
                    password = "AdminPassword123!",
                    username = "offlineadmin"
                )
            )

            Then("it still stores the admin under a deterministic local ID, but says it has no auth account and why") {
                result.shouldBeInstanceOf<BootstrapAdminCreatedWithoutAuthAccount> {
                    it.userId shouldBe "admin-local-offlineadmin"
                    it.email shouldBe email("offlineadmin@opira.org")
                    it.username shouldBe "offlineadmin"
                    it.reason shouldBe "Supabase unreachable"
                }
                val user = checkNotNull(savedUser)
                user.userId shouldBe "admin-local-offlineadmin"
                user.email shouldBe email("offlineadmin@opira.org")
                user.roles shouldContain ADMIN_ROLE
            }
        }

        When("no user exists and the external signup throws") {
            val result = executeBootstrap(
                emailFinder = { null },
                usernameFinder = { null },
                userSaver = { UserSaved },
                signupHandler = { _, _, _, _ -> error("Connection refused") },
                command = BootstrapAdminCommand(
                    email = "refused@opira.org",
                    password = "AdminPassword123!",
                    username = "refused"
                )
            )

            Then("the exception's message is the reason, and the admin is flagged as having no auth account") {
                result.shouldBeInstanceOf<BootstrapAdminCreatedWithoutAuthAccount> {
                    it.userId shouldBe "admin-local-refused"
                    it.reason shouldBe "Connection refused"
                }
            }
        }

        When("no user exists and saveUser fails") {
            val result = executeBootstrap(
                emailFinder = { null },
                usernameFinder = { null },
                userSaver = { RegistrationError(listOf("Disk full")) },
                command = BootstrapAdminCommand(
                    email = "fail@opira.org",
                    password = "AdminPassword123!",
                    username = "fail"
                )
            )

            Then("it should return BootstrapAdminError") {
                result.shouldBeInstanceOf<BootstrapAdminError> {
                    it.message shouldBe "Disk full"
                }
            }
        }
    }
})
