package org.opira.user.application.usecase.auth

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.auth.SignupCanceler
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.UserSaver
import org.opira.user.domain.core.RegistrationError
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.application.ports.outbound.auth.AuthRegistrationPorts
import org.opira.user.application.ports.outbound.auth.UserUniquenessPorts
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.application.ports.outbound.auth.SsoUserSyncer
import org.opira.user.domain.core.SsoSignupCommand
import org.opira.user.domain.core.SsoUserSync
import org.opira.user.domain.core.UserEntity
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.UserFieldErrorSource
import org.opira.user.domain.core.StandardSignupCommand
import org.opira.user.domain.core.UserSaved
import org.opira.user.domain.core.email

class UserSignupUseCaseTest : BehaviorSpec({


    val emailFoundFn = EmailUniquenessChecker { UniquenessCheckResult(exists = true) }
    val emailNotFoundFn = EmailUniquenessChecker { UniquenessCheckResult(exists = false) }
    val usernameFoundFn = UsernameUniquenessChecker { UniquenessCheckResult(exists = true) }
    val usernameNotFoundFn = UsernameUniquenessChecker { UniquenessCheckResult(exists = false) }
    val signupCanceler = SignupCanceler {}


    suspend fun executeSignup(
        emailUniquenessChecker: EmailUniquenessChecker,
        userNameUniquenessChecker: UsernameUniquenessChecker,
        userSaver: UserSaver,
        signupHandler: SignupHandler,
        signupCanceler: SignupCanceler,
        command: StandardSignupCommand
    ): SignupBaseResponse {
        val uniquenessPorts = object : UserUniquenessPorts {
            override val emailChecker = emailUniquenessChecker
            override val usernameChecker = userNameUniquenessChecker
        }
        val authPorts = object : AuthRegistrationPorts {
            override val handler = signupHandler
            override val canceler = signupCanceler
        }

        return standardSignUp(
            uniqueness = uniquenessPorts,
            saveUser = userSaver,
            auth = authPorts,
            command = command
        )
    }

    Given("a valid username and email that do not already exist") {
        val username = "user123"
        val typedEmail = "Test@Example.com"
        val password = "secret"

        When("external signup succeeds and repository save is successful") {
            Then("it should return SignupSuccess and save the user") {

                val signupFn = SignupHandler { em, _, pass, _ ->
                    em shouldBe email(typedEmail)
                    pass shouldBe password
                    SignupSuccess(userId = "uid-123", email = em)
                }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = password)
                )

                result.shouldBeInstanceOf<SignupSuccess> {
                    it.userId shouldBe "uid-123"
                    it.email shouldBe email("test@example.com")
                }

            }
        }
    }

    Given("invalid user input with blank username and invalid email") {
        val username = ""
        val typedEmail = "invalid.email"

        When("signing up with such input") {
            then("it should return SignupError with validation messages and not call external signup") {

                var externalCalled = 0
                val signupFn = SignupHandler { _, _, _, _ ->
                    externalCalled++
                    SignupSuccess("should-not-be-used", email("unused@example.com"))
                }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = null)
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors.shouldContainAll(
                        listOf(
                            "User name cannot be null, empty or blank",
                            "Invalid email format",
                        )
                    )
                }

                externalCalled shouldBe 0

            }
        }
    }

    Given("a password that is too short, or none") {
        suspend fun signUpWith(password: String?, typedEmail: String = "reader@example.com"): Pair<SignupBaseResponse, Int> {
            var accountsCreated = 0
            val answer = executeSignup(
                emailUniquenessChecker = emailNotFoundFn,
                userNameUniquenessChecker = usernameNotFoundFn,
                userSaver = { UserSaved },
                signupHandler = { email, _, _, _ ->
                    accountsCreated++
                    SignupSuccess("uid-1", email)
                },
                signupCanceler = signupCanceler,
                command = StandardSignupCommand(username = "reader", email = typedEmail, password = password)
            )
            return answer to accountsCreated
        }

        When("signing up with it") {
            val refused = listOf(null, "", "12345").map { signUpWith(it) }
            val accepted = signUpWith("123456")

            Then("the answer names the password and its rule, and no account is created") {
                val message = "Password must be at least 6 characters"
                refused.forEach {
                    it shouldBe (SignupError(listOf(message), mapOf(UserFieldErrorSource.PASSWORD to listOf(message))) to 0)
                }
            }

            Then("the shortest password allowed is accepted") {
                accepted shouldBe (SignupSuccess("uid-1", email("reader@example.com")) to 1)
            }
        }

        When("the email is wrong too") {
            val (answer, _) = signUpWith(password = "12345", typedEmail = "not an email")

            Then("both mistakes are reported at once") {
                answer.shouldBeInstanceOf<SignupError>().fieldErrors.keys shouldBe
                    setOf(UserFieldErrorSource.PASSWORD, UserFieldErrorSource.EMAIL)
            }
        }
    }

    Given("an email that already exists") {
        val username = "newuser"
        val typedEmail = "exists@example.com"

        When("signing up") {
            then("it should return SignupError about existing email and not call external signup") {
                var called = 0
                val signupFn = SignupHandler { _, _, _, _ ->
                    called++
                    SignupSuccess("uid", email("unused@example.com"))
                }

                val result = executeSignup(
                    emailUniquenessChecker = emailFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe listOf("User with email $typedEmail already exists")
                }

                called shouldBe 0

            }
        }
    }

    Given("a username that already exists") {
        val username = "existing"
        val typedEmail = "unique@example.com"

        When("signing up") {
            then("it should return SignupError about existing username and not call external signup") {

                var called = 0
                val signupFn = SignupHandler { _, _, _, _ ->
                    called++
                    SignupSuccess("uid", email("unused@example.com"))
                }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe listOf("User with user name $username already exists")
                }

                called shouldBe 0

            }
        }
    }

    Given("both email and username already exist") {
        val username = "existing"
        val typedEmail = "exists@example.com"

        When("signing up") {
            then("it should return aggregated SignupError and not call external signup") {
                val signupFn = SignupHandler { _, _, _, _ -> SignupSuccess("uid", email("unused@example.com")) }

                val result = executeSignup(
                    emailUniquenessChecker = emailFoundFn,
                    userNameUniquenessChecker = usernameFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors.shouldContainAll(
                        listOf(
                            "User with email $typedEmail already exists",
                            "User with user name $username already exists"
                        )
                    )
                }

            }
        }
    }

    Given("an email that is not valid and a username already taken") {
        listOf("invalid.email", " ").forEach { typedEmail ->
            When("signing up as '$typedEmail'") {
                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = { _, _, _, _ -> error("no account is asked for") },
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = "existing", email = typedEmail, password = "secret")
                )

                Then("both mistakes are reported, once each") {
                    result shouldBe SignupError(
                        messageErrors = listOf("Invalid email format", "User with user name existing already exists"),
                        fieldErrors = mapOf(
                            UserFieldErrorSource.EMAIL to listOf("Invalid email format"),
                            UserFieldErrorSource.USERNAME to listOf("User with user name existing already exists"),
                        ),
                    )
                }
            }
        }
    }

    Given("external signup returns failure") {
        val username = "userx"
        val typedEmail = "testx@example.com"

        When("signing up") {
            then("it should return the same SignupError and not save the user") {

                val externalError = listOf("External signup failure")
                val signupFn = SignupHandler { _, _, _, _ -> SignupError(externalError) }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe externalError
                }

            }
        }
    }

    Given("external signup succeeds but repository save fails with exception") {
        val username = "userz"
        val typedEmail = "testz@example.com"

        When("signing up") {
            then("it should return SignupError with the save error message") {

                val signupFn = SignupHandler { em, _, _, _ -> SignupSuccess(userId = "z-1", email = em) }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { _ -> RegistrationError(listOf("save error")) },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe listOf("save error")
                }

            }
        }
    }

    Given("external signup succeeds but repository save fails") {
        val username = "userc"
        val typedEmail = "testc@example.com"

        When("signing up") {
            then("it should call signupCanceler") {

                val signupFn = SignupHandler { em, _, _, _ -> SignupSuccess(userId = "c-1", email = em) }

                var canceledUserId: String? = null
                val trackingCanceler = SignupCanceler { userId -> canceledUserId = userId }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { _ -> RegistrationError(listOf("save error")) },
                    signupHandler = signupFn,
                    signupCanceler = trackingCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError>()
                canceledUserId shouldBe "c-1"

            }
        }
    }

    Given("external signup succeeds but repository save fails with field errors") {
        val username = "userf"
        val typedEmail = "testf@example.com"

        When("signing up") {
            then("it should return SignupError with the same field errors") {

                val expectedFieldErrors = mapOf(UserFieldErrorSource.USERNAME to listOf("too short"))
                val signupFn = SignupHandler { em, _, _, _ -> SignupSuccess(userId = "f-1", email = em) }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { _ -> RegistrationError(listOf("save error"), expectedFieldErrors) },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.fieldErrors shouldBe expectedFieldErrors
                }
            }
        }
    }

    Given("the email uniqueness check fails with an infrastructure error") {
        val username = "usery"
        val typedEmail = "testy@example.com"

        When("signing up") {
            then("it should return SignupError describing the check failure and not call external signup") {
                var called = 0
                val signupFn = SignupHandler { _, _, _, _ ->
                    called++
                    SignupSuccess("uid", email("unused@example.com"))
                }
                val failingEmailFn = EmailUniquenessChecker { UniquenessCheckError("Connect timeout has expired") }

                val result = executeSignup(
                    emailUniquenessChecker = failingEmailFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = { UserSaved },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe listOf("Connect timeout has expired")
                    it.fieldErrors shouldBe mapOf(UserFieldErrorSource.GENERIC to listOf("Connect timeout has expired"))
                }

                called shouldBe 0
            }
        }
    }

    Given("external signup returns SignupError") {
        val username = "usern"
        val typedEmail = "testn@example.com"

        When("signing up") {
            then("it should not call userSaver") {

                var saverCalled = 0
                val signupFn = SignupHandler { _, _, _, _ -> SignupError(listOf("external error")) }

                val result = executeSignup(
                    emailUniquenessChecker = emailNotFoundFn,
                    userNameUniquenessChecker = usernameNotFoundFn,
                    userSaver = {
                        saverCalled++
                        UserSaved
                    },
                    signupHandler = signupFn,
                    signupCanceler = signupCanceler,
                    command = StandardSignupCommand(username = username, email = typedEmail, roles = listOf("user"), password = "secret")
                )

                result.shouldBeInstanceOf<SignupError> {
                    it.messageErrors shouldBe listOf("external error")
                }

                saverCalled shouldBe 0

            }
        }
    }

    Given("the auth server cannot be reached during signup") {
        var saveCalls = 0
        val signupFn = SignupHandler { _, _, _, _ -> error("auth server unreachable") }

        When("signing up") {
            val result = executeSignup(
                emailUniquenessChecker = emailNotFoundFn,
                userNameUniquenessChecker = usernameNotFoundFn,
                userSaver = {
                    saveCalls++
                    UserSaved
                },
                signupHandler = signupFn,
                signupCanceler = signupCanceler,
                command = StandardSignupCommand(username = "usery", email = "testy@example.com", roles = listOf("user"), password = "secret")
            )

            Then("it answers with the failure and stores no user") {
                result shouldBe SignupError(listOf("The account could not be created. Try again later."))
                saveCalls shouldBe 0
            }
        }
    }

    Given("external signup succeeds but storing the user throws") {
        var canceledUserId: String? = null
        val signupFn = SignupHandler { em, _, _, _ -> SignupSuccess(userId = "t-1", email = em) }

        When("signing up") {
            val result = executeSignup(
                emailUniquenessChecker = emailNotFoundFn,
                userNameUniquenessChecker = usernameNotFoundFn,
                userSaver = { _ -> error("database unreachable") },
                signupHandler = signupFn,
                signupCanceler = SignupCanceler { userId -> canceledUserId = userId },
                command = StandardSignupCommand(username = "usert", email = "testt@example.com", roles = listOf("user"), password = "secret")
            )

            Then("it answers with the failure and deletes the account the auth server created") {
                result shouldBe SignupError(listOf("The account could not be created. Try again later."))
                canceledUserId shouldBe "t-1"
            }
        }
    }

    Given("an SSO sign-up sent by the auth server") {
        var synced: SsoUserSync? = null
        val syncSsoUser = SsoUserSyncer { sync ->
            synced = sync
            UserEntity(userId = sync.userId, email = sync.email, username = sync.usernameIfNew, roles = sync.rolesIfNew)
        }
        val command = SsoSignupCommand(
            id = "1a2b3c4d-0000-4000-8000-000000000000",
            email = email("jane.doe@example.com"),
            firstName = "Jane",
            lastName = " ",
            picture = "https://example.com/jane.png",
            emailVerified = true,
        )

        When("ssoSignUp is executed") {
            val result = ssoSignUp(syncSsoUser = syncSsoUser, command = command)

            Then("it hands the event to the sync, with the username and roles kept for a user it creates") {
                result shouldBe SignupSuccess(userId = "1a2b3c4d-0000-4000-8000-000000000000", email = email("jane.doe@example.com"))
                synced shouldBe SsoUserSync(
                    userId = "1a2b3c4d-0000-4000-8000-000000000000",
                    email = email("jane.doe@example.com"),
                    emailVerified = true,
                    rolesIfNew = listOf("user"),
                    firstNameIfNone = "Jane",
                    pictureIfNone = "https://example.com/jane.png",
                )
            }

            Then("a new user is named after the email, or after the email and the id when that name is taken") {
                (val usernameIfNew, val usernameIfTaken) = synced.shouldNotBeNull()
                usernameIfNew shouldBe "jane.doe"
                usernameIfTaken shouldBe "jane.doe-1a2b3c4d"
            }
        }
    }

    Given("an SSO sign-up whose sync fails") {
        val syncSsoUser = SsoUserSyncer { error("database unreachable") }

        When("ssoSignUp is executed") {
            val result = ssoSignUp(syncSsoUser = syncSsoUser, command = SsoSignupCommand(id = "sso-1", email = email("sso@example.com")))

            Then("it answers with the failure, without its cause") {
                result shouldBe SignupError(listOf("The account could not be created. Try again later."))
            }
        }
    }
})
