package org.opira.user.application.usecase.auth

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.EmailVerificationMarker
import org.opira.user.application.ports.outbound.auth.UserAuthSyncer
import org.opira.user.application.ports.outbound.auth.UserByIdFinder
import org.opira.user.application.ports.outbound.search.UserFinder
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.ConfirmEmailCommand
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.UserUpdateError
import org.opira.user.domain.core.UserUpdateSuccess
import org.opira.user.domain.core.StandardUpdateUserCommand
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.SsoUpdateUserCommand
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.UserSaved
import org.opira.user.domain.core.email

private const val EXPECTED_ROLLBACK_PERSIST_CALL_COUNT = 2

class UserUpdateUseCaseTest : BehaviorSpec({

    val existingUser = User(
        userId = "uid-123",
        email = email("old@example.com"),
        username = "olduser",
        name = "Old",
        firstName = "User",
        roles = listOf("user"),
        phoneNumber = "123456789",
        address = "Old Address"
    )

    val userFinder = object : UserFinder {
        override suspend fun findUserById(id: String): User? = if (id == "uid-123") existingUser else null
        override suspend fun findUserByUsername(username: String): User? = null
        override suspend fun findUserByEmail(email: Email): User? = null
        override suspend fun doesEmailExist(email: Email): Boolean = false
        override suspend fun doesUsernameExist(username: String): Boolean = false

    }

    suspend fun executeUpdate(
        userFinder: UserFinder,
        persistUser: UserSaver,
        syncUserAuth: UserAuthSyncer,
        command: StandardUpdateUserCommand,
    ) = standardUpdateUser(
        findUserById = UserByIdFinder(userFinder::findUserById),
        persistUser = persistUser,
        syncUserAuth = syncUserAuth,
        emailUniquenessChecker = EmailUniquenessChecker { UniquenessCheckResult(userFinder.doesEmailExist(it)) },
        usernameUniquenessChecker = UsernameUniquenessChecker { UniquenessCheckResult(userFinder.doesUsernameExist(it)) },
        command = command
    )

    Given("a valid StandardUpdateUserCommand for an existing user") {
        val validationData = StandardUpdateUserCommand(
            userId = "uid-123",
            email = "new@example.com",
            username = "newuser",
            lastName = "New",
            firstName = "User",
            roles = listOf("user", "admin"),
            phoneNumber = "987654321",
            address = "New Address"
        )

        When("both persist and auth sync savers succeed") {
            var persistedUser: UserEntity? = null
            var syncedUser: UserEntity? = null

            val persistUser = UserSaver { newUser ->
                persistedUser = newUser
                UserSaved
            }
            val syncUserAuth = UserAuthSyncer { newUser ->
                syncedUser = newUser
                UserSaved
            }

            Then("it should return UserUpdateSuccess and both savers should be called") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateSuccess>()
                persistedUser?.email shouldBe email("new@example.com")
                syncedUser?.email shouldBe email("new@example.com")
                syncedUser?.roles shouldBe listOf("user", "admin") // Uses incoming roles when provided
            }
        }

        When("persist saver succeeds but auth sync saver fails") {
            var persistSavedCount = 0
            var lastPersistedUser: UserEntity? = null

            val persistUser = UserSaver { newUser ->
                persistSavedCount++
                lastPersistedUser = newUser
                UserSaved
            }
            val syncUserAuth = UserAuthSyncer { _ ->
                RegistrationError(listOf("secondary storage error"))
            }

            Then("it should return UserUpdateError and rollback the persist saver to the old state") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("secondary storage error")
                }

                // 1st call: update to new data
                // 2nd call: rollback to old data
                persistSavedCount shouldBe EXPECTED_ROLLBACK_PERSIST_CALL_COUNT
                lastPersistedUser?.email shouldBe email("old@example.com")
                lastPersistedUser?.username shouldBe "olduser"
                lastPersistedUser?.address shouldBe "Old Address"
            }
        }

        When("auth sync fails and putting the old user back fails too") {
            var persistCalls = 0
            val persistUser = UserSaver { newUser ->
                persistCalls++
                if (persistCalls == 1) UserSaved else RegistrationError(listOf("rollback storage error"))
            }
            val syncUserAuth = UserAuthSyncer { _ -> RegistrationError(listOf("secondary storage error")) }

            Then("the update still answers with the auth sync error, after trying to put the old user back") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("secondary storage error")
                }
                persistCalls shouldBe EXPECTED_ROLLBACK_PERSIST_CALL_COUNT
            }
        }

        When("auth sync fails and putting the old user back throws") {
            var persistCalls = 0
            val persistUser = UserSaver { newUser ->
                persistCalls++
                if (persistCalls == 1) UserSaved else error("database unreachable")
            }
            val syncUserAuth = UserAuthSyncer { _ -> RegistrationError(listOf("secondary storage error")) }

            Then("the update still answers with the auth sync error, after trying to put the old user back") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("secondary storage error")
                }
                persistCalls shouldBe EXPECTED_ROLLBACK_PERSIST_CALL_COUNT
            }
        }

        When("the auth server cannot be reached during auth sync") {
            val persisted = mutableListOf<UserEntity>()
            val persistUser = UserSaver { user ->
                persisted += user
                UserSaved
            }
            val syncUserAuth = UserAuthSyncer { _ -> error("auth server unreachable") }

            Then("it answers with the failure and puts the old user back") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("The profile could not be saved. Try again later.")
                }
                persisted.map { it.email } shouldBe listOf(email("new@example.com"), email("old@example.com"))
            }
        }

        When("persist saver fails") {
            var syncAuthCalled = false

            val persistUser = UserSaver { _ ->
                RegistrationError(listOf("primary storage error"))
            }
            val syncUserAuth = UserAuthSyncer { user ->
                syncAuthCalled = true
                UserSaved
            }

            Then("it should return UserUpdateError and not call auth sync saver") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("primary storage error")
                }
                syncAuthCalled shouldBe false
            }
        }
    }

    Given("invalid StandardUpdateUserCommand (missing fields that should fallback to existing)") {
        val invalidData = StandardUpdateUserCommand(
            userId = "uid-123",
            email = "new@example.com"
            // missing username, lastName, etc. should fallback to existingUser values
        )

        When("updating") {
            var persistedUser: UserEntity? = null

            val persistUser = UserSaver { newUser ->
                persistedUser = newUser
                UserSaved
            }
            val syncUserAuth = UserAuthSyncer { UserSaved }

            Then("it should return UserUpdateSuccess with fallback values applied") {
                val result = executeUpdate(userFinder, persistUser, syncUserAuth, invalidData)

                result.shouldBeInstanceOf<UserUpdateSuccess>()
                persistedUser?.email shouldBe email("new@example.com")
                persistedUser?.username shouldBe "olduser"
                persistedUser?.lastName shouldBe "Old"
                persistedUser?.firstName shouldBe "User"
                persistedUser?.roles shouldBe listOf("user") // inherited roles
                persistedUser?.phoneNumber shouldBe "123456789"
                persistedUser?.address shouldBe "Old Address"
            }
        }
    }

    Given("a user whose stored email the sign-up form would refuse") {
        val storedEmail = email("o'brien@example.com")
        val finder = object : UserFinder by userFinder {
            override suspend fun findUserById(id: String): User? = existingUser.copy(email = storedEmail)
        }

        When("they change their first name") {
            val command = StandardUpdateUserCommand(userId = "uid-123", firstName = "Pat")
            val result = executeUpdate(finder, { UserSaved }, { UserSaved }, command)

            Then("it is saved, and the email stays as it was") {
                result.shouldBeInstanceOf<UserUpdateSuccess> { (val user) ->
                    (val firstName, val email) = user
                    firstName shouldBe "Pat"
                    email shouldBe storedEmail
                }
            }
        }

        When("an admin saves them, with the same email typed in capitals") {
            val command = StandardUpdateUserCommand(userId = "uid-123", email = "O'Brien@Example.com", firstName = "Pat")
            val result = executeUpdate(finder, { UserSaved }, { UserSaved }, command)

            Then("the email has not changed, so its form is not checked") {
                result.shouldBeInstanceOf<UserUpdateSuccess> { (val user) -> user.email shouldBe storedEmail }
            }
        }

        When("the email is changed to one that is not valid") {
            val command = StandardUpdateUserCommand(userId = "uid-123", email = "not-an-email")
            val result = executeUpdate(finder, { UserSaved }, { UserSaved }, command)

            Then("it is refused: a new email is always checked") {
                result.shouldBeInstanceOf<UserUpdateError> { (val fieldErrors) ->
                    fieldErrors shouldBe mapOf(UserFieldErrorSource.EMAIL to listOf("Invalid email format"))
                }
            }
        }
    }

    Given("an admin who types an email that is not valid and a username already taken") {
        val finder = object : UserFinder by userFinder {
            override suspend fun doesUsernameExist(username: String): Boolean = true
        }

        When("they save the user") {
            val command = StandardUpdateUserCommand(userId = "uid-123", email = "not-an-email", username = "taken")
            val result = executeUpdate(finder, { UserSaved }, { UserSaved }, command)

            Then("both mistakes are reported, once each") {
                result shouldBe UserUpdateError(
                    messageErrors = listOf("Invalid email format", "User with user name taken already exists"),
                    fieldErrors = mapOf(
                        UserFieldErrorSource.EMAIL to listOf("Invalid email format"),
                        UserFieldErrorSource.USERNAME to listOf("User with user name taken already exists"),
                    ),
                )
            }
        }
    }

    Given("an SSO update sent by the auth server") {
        // phoneNumber, username and roles are not in the event; a blank address counts as not there.
        val ssoData = SsoUpdateUserCommand(
            userId = "uid-123",
            email = email("sso.updated@example.com"),
            firstName = "GoogleFirst",
            lastName = "GoogleLast",
            picture = "https://google.com/pic.jpg",
            address = "  ",
            emailVerified = true,
        )
        val storedUser = UserEntity(
            userId = "uid-123", email = email("sso.updated@example.com"), username = "olduser", roles = listOf("user"),
        )
        var synced: SsoUserSync? = null
        val syncSsoUser = SsoUserSyncer { sync ->
            synced = sync
            storedUser
        }

        When("ssoUpdateUser is executed") {
            val result = ssoUpdateUser(syncSsoUser = syncSsoUser, command = ssoData)

            Then("it hands over only what the event carries, the name and picture as a fallback, and answers with the user as stored") {
                result shouldBe UserUpdateSuccess(storedUser)
                synced shouldBe SsoUserSync(
                    userId = "uid-123",
                    email = email("sso.updated@example.com"),
                    emailVerified = true,
                    firstNameIfNone = "GoogleFirst",
                    lastNameIfNone = "GoogleLast",
                    pictureIfNone = "https://google.com/pic.jpg",
                )
            }

            Then("a new user gets the same two names as from a sign-up event") {
                (val usernameIfNew, val usernameIfTaken) = synced.shouldNotBeNull()
                usernameIfNew shouldBe "sso.updated"
                usernameIfTaken shouldBe "sso.updated-uid-123"
            }
        }
    }

    Given("an SSO update whose event carries roles") {
        var synced: SsoUserSync? = null
        val syncSsoUser = SsoUserSyncer { sync ->
            synced = sync
            UserEntity(userId = sync.userId, email = sync.email, username = null, roles = sync.roles.orEmpty())
        }

        When("ssoUpdateUser is executed") {
            ssoUpdateUser(
                syncSsoUser = syncSsoUser,
                command = SsoUpdateUserCommand(userId = "uid-123", email = email("a@example.com"), roles = listOf("user", "admin")),
            )

            Then("the roles are set on the user, new or not") {
                synced?.roles shouldBe listOf("user", "admin")
            }
        }
    }

    Given("an SSO update without a user id, or without an email") {
        listOf(
            SsoUpdateUserCommand(userId = null, email = email("a@example.com")),
            SsoUpdateUserCommand(userId = "uid-123", email = null),
        ).forEach { command ->
            When("ssoUpdateUser is executed with $command") {
                var syncCalls = 0
                val syncSsoUser = SsoUserSyncer { sync ->
                    syncCalls++
                    UserEntity(userId = sync.userId, email = sync.email, username = null, roles = emptyList())
                }
                val result = ssoUpdateUser(syncSsoUser = syncSsoUser, command = command)

                Then("it is refused without reaching the sync") {
                    result.shouldBeInstanceOf<UserUpdateError>()
                    syncCalls shouldBe 0
                }
            }
        }
    }

    Given("an SSO update whose sync fails") {
        val ssoData = SsoUpdateUserCommand(userId = "uid-123", email = email("sso.updated@example.com"))
        val syncSsoUser = SsoUserSyncer { error("database unreachable") }

        When("ssoUpdateUser is executed") {
            val result = ssoUpdateUser(syncSsoUser = syncSsoUser, command = ssoData)

            Then("it answers with the failure, without its cause") {
                result shouldBe UserUpdateError(listOf("The profile could not be saved. Try again later."))
            }
        }
    }

    Given("a user who confirmed their email") {
        val command = ConfirmEmailCommand("uid-123")
        val storedUser = UserEntity(
            userId = "uid-123", email = email("reader@example.com"), username = "reader", roles = listOf("user"),
        )

        When("the user is stored") {
            val marked = mutableListOf<String>()
            val result = confirmEmail(
                markEmailVerified = EmailVerificationMarker { userId ->
                    marked += userId
                    storedUser
                },
                command = command,
            )

            Then("the email of that user is marked, and the answer is the user as stored") {
                marked shouldBe listOf("uid-123")
                result shouldBe UserUpdateSuccess(storedUser)
            }
        }

        When("no such user is stored") {
            val result = confirmEmail(markEmailVerified = EmailVerificationMarker { null }, command = command)

            Then("it says so") {
                result shouldBe UserUpdateError(listOf("User with id uid-123 not found"))
            }
        }

        When("the store fails") {
            val result = confirmEmail(
                markEmailVerified = EmailVerificationMarker { error("database unreachable") },
                command = command,
            )

            Then("it answers with the failure, without its cause") {
                result shouldBe UserUpdateError(listOf("The profile could not be saved. Try again later."))
            }
        }
    }

    Given("a stored user without an email") {
        val finder = object : UserFinder by userFinder {
            override suspend fun findUserById(id: String): User? = existingUser.copy(email = null)
        }

        When("they are updated") {
            val result = executeUpdate(finder, { UserSaved }, { UserSaved }, StandardUpdateUserCommand(userId = "uid-123", firstName = "Pat"))

            Then("it is refused, and says why") {
                result.shouldBeInstanceOf<UserUpdateError> { (val messageErrors) ->
                    messageErrors shouldBe listOf("User with id uid-123 has no email")
                }
            }
        }
    }

    Given("a non-existing user id") {
        val validationData = StandardUpdateUserCommand(
            userId = "non-existent",
            email = "test@example.com",
            username = "test",
            lastName = "Test",
            firstName = "Test",
            roles = listOf("user"),
            phoneNumber = "123",
            address = "Test"
        )

        When("updating") {
            Then("it should return UserUpdateError about user not found") {
                val result = executeUpdate(userFinder, { UserSaved }, { UserSaved }, validationData)

                result.shouldBeInstanceOf<UserUpdateError> {
                    it.messageErrors shouldBe listOf("User with id non-existent not found")
                }
            }
        }
    }
})
