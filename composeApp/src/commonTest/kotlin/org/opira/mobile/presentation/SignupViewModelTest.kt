package org.opira.mobile.presentation

import androidx.compose.ui.focus.FocusState
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.opira.common.types.MailCatcherFinder
import org.opira.mobile.email
import org.opira.mobile.screens.whereTheLinkIs
import org.opira.user.application.ports.inbound.auth.UserLoginUseCase
import org.opira.user.application.ports.outbound.auth.EmailUniquenessChecker
import org.opira.user.application.ports.outbound.auth.SignupHandler
import org.opira.user.application.ports.outbound.auth.UsernameUniquenessChecker
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.SignupBaseResponse
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.domain.core.UniquenessCheckError
import org.opira.user.domain.core.UniquenessCheckResponse
import org.opira.user.domain.core.UniquenessCheckResult
import org.opira.user.domain.core.UserFieldErrorSource

@OptIn(ExperimentalCoroutinesApi::class)
class SignupViewModelTest : BehaviorSpec({

    val testDispatcher = StandardTestDispatcher()

    beforeSpec { Dispatchers.setMain(testDispatcher) }
    afterSpec { Dispatchers.resetMain() }

    fun focus(isFocused: Boolean) = object : FocusState {
        override val isFocused: Boolean = isFocused
        override val hasFocus: Boolean = isFocused
        override val isCaptured: Boolean = false
    }

    val noOpEmailChecker = EmailUniquenessChecker { UniquenessCheckResult(exists = false) }
    val noOpUsernameChecker = UsernameUniquenessChecker { UniquenessCheckResult(exists = false) }
    val noMailCatcher = MailCatcherFinder { null }
    val successHandler: SignupHandler = { _, _, _, _ -> SignupSuccess("uid", email("user@example.com")) }
    val noOpLoginUseCase: UserLoginUseCase = { _ -> LoginSuccess("Success") }

    Given("A freshly created SignupViewModel") {
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)

        Then("initial uiState should have empty fields, no errors, and password hidden") {
            vm.uiState.value.username.shouldBe("")
            vm.uiState.value.password.shouldBe("")
            vm.uiState.value.email.shouldBe("")
            vm.uiState.value.usernameError.shouldBe(null)
            vm.uiState.value.emailError.shouldBe(null)
            vm.uiState.value.formError.shouldBe(null)
            vm.uiState.value.hidePwd.shouldBeTrue()
        }
    }

    Given("A SignupViewModel for an auth server without a Google provider") {
        val vm = SignupViewModel(
            successHandler,
            noOpLoginUseCase,
            noOpEmailChecker,
            noOpUsernameChecker,
            noMailCatcher,
            googleSignInEnabled = false,
        )

        Then("the Google button is off from the start, as on the login screen: it would only fail") {
            vm.uiState.value.googleSignInEnabled.shouldBeFalse()
        }

        When("the user types and the form is cleared") {
            vm.onIntent(SignupIntent.UpdateEmail("user@example.com"))
            vm.onIntent(SignupIntent.ClearForm)

            Then("it stays off: clearing the form never switches the Google button back on") {
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.googleSignInEnabled.shouldBeFalse()
            }
        }
    }

    Given("A SignupViewModel built the usual way") {
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)

        Then("Google sign-up is offered, as before") {
            vm.uiState.value.googleSignInEnabled.shouldBeTrue()
        }
    }

    Given("Updating fields and toggling password visibility via MVI intents") {
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)

        When("UpdateUsername intent is dispatched") {
            vm.onIntent(SignupIntent.UpdateUsername("john"))
            Then("username should update") { vm.uiState.value.username.shouldBe("john") }
        }

        When("UpdatePassword intent is dispatched") {
            vm.onIntent(SignupIntent.UpdatePassword("secret"))
            Then("password should update") { vm.uiState.value.password.shouldBe("secret") }
        }

        When("UpdateEmail intent is dispatched") {
            vm.onIntent(SignupIntent.UpdateEmail("john@example.com"))
            Then("email should update") { vm.uiState.value.email.shouldBe("john@example.com") }
        }

        When("TogglePasswordVisibility intent is dispatched twice") {
            val initial = vm.uiState.value.hidePwd
            vm.onIntent(SignupIntent.TogglePasswordVisibility)
            Then("it should invert the value") { vm.uiState.value.hidePwd.shouldBe(!initial) }
            And("toggling again restores the original") {
                vm.onIntent(SignupIntent.TogglePasswordVisibility)
                vm.uiState.value.hidePwd.shouldBe(initial)
            }
        }
    }

    Given("clearForm behavior") {
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)
        vm.onIntent(SignupIntent.UpdateUsername("john"))
        vm.onIntent(SignupIntent.UpdatePassword("secret"))
        vm.onIntent(SignupIntent.UpdateEmail("john@example.com"))
        vm.onIntent(SignupIntent.TogglePasswordVisibility)

        When("ClearForm intent is dispatched") {
            vm.onIntent(SignupIntent.ClearForm)
            Then("fields, usernameError and formError are reset; emailError and hidePwd are NOT reset") {
                vm.uiState.value.username.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.usernameError.shouldBe(null)
                vm.uiState.value.formError.shouldBe(null)
                vm.uiState.value.hidePwd.shouldBeFalse()
            }
        }
    }

    Given("onEmailLeave scenarios") {
        val existingEmails = mutableSetOf<String>()
        val emailChecker = EmailUniquenessChecker { UniquenessCheckResult(exists = it.value in existingEmails) }
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, emailChecker, noOpUsernameChecker, noMailCatcher)

        When("not focused and email exists") {
            vm.updateEmail("exists@example.com")
            existingEmails += "exists@example.com"

            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }

            Then("emailError should be set") {
                vm.uiState.value.emailError.shouldBe("Email exists@example.com already exists")
            }
        }

        When("not focused and the email that exists was typed with capitals and a space") {
            vm.updateEmail("Exists@Example.com ")
            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }

            Then("it is the same address, so it is taken too") {
                vm.uiState.value.emailError.shouldBe("Email exists@example.com already exists")
            }
        }

        When("not focused and email is invalid") {
            vm.updateEmail("invalid-email")

            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }

            Then("emailError should be set to invalid format") {
                vm.uiState.value.emailError.shouldBe("Invalid email format")
            }
        }

        When("not focused and email does NOT exist") {
            vm.updateEmail("free@example.com")
            existingEmails.remove("free@example.com")

            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }

            Then("emailError should be cleared") { vm.uiState.value.emailError.shouldBe(null) }
        }

        When("email is empty and not focused") {
            vm.updateEmail("again@example.com")
            existingEmails += "again@example.com"
            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }
            vm.uiState.value.emailError.shouldBe("Email again@example.com already exists")

            vm.updateEmail("")
            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }
            Then("emailError remains unchanged when email is empty") {
                vm.uiState.value.emailError.shouldBe("Email again@example.com already exists")
            }
        }

        When("focused, nothing should happen") {
            vm.updateEmail("whatever@example.com")
            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(true))
                advanceUntilIdle()
            }
            Then("emailError stays as before") {
                vm.uiState.value.emailError.shouldBe("Email again@example.com already exists")
            }
        }
    }

    Given("the email uniqueness check fails (network/infra error)") {
        val failingEmailChecker = EmailUniquenessChecker { UniquenessCheckError("Connect timeout has expired") }
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, failingEmailChecker, noOpUsernameChecker, noMailCatcher)
        vm.updateEmail("someone@example.com")

        When("not focused") {
            TestScope(testDispatcher).runTest {
                vm.onEmailLeave(focus(false))
                advanceUntilIdle()
            }

            Then("checkError is set instead of throwing, and emailError stays untouched") {
                vm.uiState.value.checkError.shouldBe("Couldn't verify email availability. Check your connection and try again.")
                vm.uiState.value.emailError.shouldBe(null)
            }
        }
    }

    Given("a backend that refuses the checks because there were too many") {
        val refusal = "Too many attempts. Wait a minute, then try again."

        /** A form filled in, whose checks answer what [answer] holds at that time. */
        class Refusing(signupHandler: SignupHandler = successHandler) {
            var answer: UniquenessCheckResponse = UniquenessCheckError(refusal, tooManyChecks = true)
            val vm = SignupViewModel(signupHandler, noOpLoginUseCase, { answer }, { answer }, noMailCatcher).apply {
                updateEmail("someone@example.com")
                updateUsername("someone")
            }

            fun send(intent: SignupIntent): SignupUiState {
                TestScope(testDispatcher).runTest {
                    vm.onIntent(intent)
                    advanceUntilIdle()
                }
                return vm.uiState.value
            }
        }

        listOf(
            "email" to SignupIntent.EmailFocusChanged(isFocused = false),
            "username" to SignupIntent.UsernameFocusChanged(isFocused = false),
        ).forEach { (field, leaving) ->
            When("the user leaves the $field field, and again once checks are answered") {
                val form = Refusing()
                val refused = form.send(leaving)
                form.answer = UniquenessCheckResult(exists = false)
                val answered = form.send(leaving)

                Then("the form gives the backend's reason and does not blame the field, then stops saying it") {
                    refused.checkError.shouldBe(refusal)
                    refused.emailError.shouldBe(null)
                    refused.usernameError.shouldBe(null)
                    answered.checkError.shouldBe(null)
                }
            }
        }

        When("the user signs up after a refused check, and the sign-up fails") {
            val form = Refusing { _, _, _, _ -> SignupError(listOf("Password too weak")) }
            form.send(SignupIntent.EmailFocusChanged(isFocused = false))
            val failed = form.send(SignupIntent.SubmitSignup)
            form.answer = UniquenessCheckResult(exists = false)
            val checkedAgain = form.send(SignupIntent.EmailFocusChanged(isFocused = false))

            Then("only the sign-up's error is left, and a check that passes does not remove it") {
                failed.checkError.shouldBe(null)
                failed.formError.shouldBe("Password too weak")
                checkedAgain.formError.shouldBe("Password too weak")
            }
        }
    }

    Given("onUsernameLeave scenarios") {
        val existingUsernames = mutableSetOf<String>()
        val usernameChecker = UsernameUniquenessChecker { UniquenessCheckResult(exists = it in existingUsernames) }
        val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, usernameChecker, noMailCatcher)
        vm.updateEmail("shown@mail.com")

        When("not focused and username exists") {
            vm.updateUsername("john")
            existingUsernames += "john"

            TestScope(testDispatcher).runTest {
                vm.onUsernameLeave(focus(false))
                advanceUntilIdle()
            }

            Then("usernameError should be set using current username in message") {
                vm.uiState.value.usernameError.shouldBe("User name john already exists")
            }
        }

        When("not focused and username does NOT exist") {
            vm.updateUsername("alice")
            existingUsernames.remove("alice")

            TestScope(testDispatcher).runTest {
                vm.onUsernameLeave(focus(false))
                advanceUntilIdle()
            }

            Then("usernameError should be cleared") { vm.uiState.value.usernameError.shouldBe(null) }
        }

        When("username empty and not focused") {
            vm.updateUsername("jane")
            existingUsernames += "jane"
            TestScope(testDispatcher).runTest {
                vm.onUsernameLeave(focus(false))
                advanceUntilIdle()
            }
            vm.uiState.value.usernameError.shouldBe("User name jane already exists")

            vm.updateUsername("")
            TestScope(testDispatcher).runTest {
                vm.onUsernameLeave(focus(false))
                advanceUntilIdle()
            }

            Then("usernameError remains unchanged when username is empty") {
                vm.uiState.value.usernameError.shouldBe("User name jane already exists")
            }
        }

        When("focused, nothing should happen") {
            vm.updateUsername("noop")
            TestScope(testDispatcher).runTest {
                vm.onUsernameLeave(focus(true))
                advanceUntilIdle()
            }
            Then("usernameError stays as before") {
                vm.uiState.value.usernameError.shouldBe("User name jane already exists")
            }
        }
    }

    Given("signup scenarios") {
        var signupResult: SignupBaseResponse = SignupSuccess(userId = "uid-1", email = email("user@example.com"))
        var signupCallCount = 0
        val signupHandlerFn: SignupHandler = { email, _, _, _ ->
            signupCallCount += 1
            if (signupResult is SignupSuccess) {
                SignupSuccess(userId = "uid-1", email = email)
            } else {
                signupResult
            }
        }
        val vm = SignupViewModel(signupHandlerFn, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)

        vm.updateUsername("validuser")
        vm.updatePassword("password123")
        vm.updateEmail("valid@example.com")
        vm.togglePasswordVisibility()

        When("signupHandler returns SignupSuccess") {
            signupResult = SignupSuccess(userId = "uid-1", email = email("valid@example.com"))
            signupCallCount = 0
            var redirected = false

            TestScope(testDispatcher).runTest {
                vm.signup { redirected = true }
                advanceUntilIdle()
            }

            Then("form is cleared, formError is null, redirect is called, hidePwd is NOT reset") {
                redirected.shouldBeTrue()
                signupCallCount.shouldBe(1)
                vm.uiState.value.username.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.formError.shouldBe(null)
                vm.uiState.value.hidePwd.shouldBeFalse()
            }
        }

        When("signupHandler returns SignupError") {
            vm.updateUsername("validuser")
            vm.updatePassword("password123")
            vm.updateEmail("valid@example.com")

            signupResult = SignupError(listOf("Account creation failed"))
            signupCallCount = 0
            var redirected = false

            TestScope(testDispatcher).runTest {
                vm.signup { redirected = true }
                advanceUntilIdle()
            }

            Then("formError is set, fields unchanged, no redirect") {
                redirected.shouldBeFalse()
                signupCallCount.shouldBe(1)
                vm.uiState.value.formError.shouldBe("Account creation failed")
                vm.uiState.value.username.shouldBe("validuser")
                vm.uiState.value.password.shouldBe("password123")
                vm.uiState.value.email.shouldBe("valid@example.com")
            }
        }

        When("signupHandler returns multiple errors") {
            vm.updateUsername("validuser")
            vm.updatePassword("password123")
            vm.updateEmail("valid@example.com")

            val errors = listOf("Email already taken", "Username already taken")
            signupResult = SignupError(errors)
            signupCallCount = 0

            TestScope(testDispatcher).runTest {
                vm.signup {}
                advanceUntilIdle()
            }

            Then("formError joins messages with newline") {
                signupCallCount.shouldBe(1)
                vm.uiState.value.formError.shouldBe(errors.joinToString("\n"))
            }
        }

        When("email is invalid and signup is called (validation now happens on leave)") {
            vm.clearForm()
            vm.updateUsername("validuser")
            vm.updatePassword("password123")
            vm.updateEmail("invalid-email")
            signupCallCount = 0

            TestScope(testDispatcher).runTest {
                vm.signup { }
                advanceUntilIdle()
            }

            Then("signupHandler IS called (no longer validated in signup)") {
                signupCallCount.shouldBe(1)
            }
        }

        When("the form is sent without an email") {
            vm.updateUsername("validuser")
            vm.updateEmail(" ")
            signupCallCount = 0
            TestScope(testDispatcher).runTest {
                vm.signup()
                advanceUntilIdle()
            }

            Then("the email field says so, and nobody is asked for an account") {
                vm.uiState.value.emailError.shouldBe("Invalid email format")
                vm.uiState.value.isLoading.shouldBeFalse()
                signupCallCount.shouldBe(0)
            }
        }

        When("signupHandler returns field-specific errors") {
            vm.updateUsername("baduser")
            vm.updateEmail("bad@mail.com")

            signupResult = SignupError(
                messageErrors = listOf("Invalid username", "Invalid email"),
                fieldErrors = mapOf(
                    UserFieldErrorSource.USERNAME to listOf("Invalid username"),
                    UserFieldErrorSource.EMAIL to listOf("Invalid email")
                )
            )
            signupCallCount = 0

            TestScope(testDispatcher).runTest {
                vm.signup {}
                advanceUntilIdle()
            }

            Then("usernameError and emailError are updated") {
                vm.uiState.value.usernameError.shouldBe("Invalid username")
                vm.uiState.value.emailError.shouldBe("Invalid email")
                vm.uiState.value.formError.shouldBe(null)
            }
        }

        When("the email and the password are both refused") {
            vm.updateEmail("bad@mail.com")
            signupResult = SignupError(
                messageErrors = listOf("Password too short", "Invalid email"),
                fieldErrors = mapOf(
                    UserFieldErrorSource.PASSWORD to listOf("Password too short"),
                    UserFieldErrorSource.EMAIL to listOf("Invalid email")
                )
            )
            TestScope(testDispatcher).runTest {
                vm.signup {}
                advanceUntilIdle()
            }

            Then("the email's error is under its field, and the password's above the form") {
                vm.uiState.value.emailError.shouldBe("Invalid email")
                vm.uiState.value.formError.shouldBe("Password too short")
            }
        }
    }

    Given("an auth server that wants the email confirmed") {
        val handler: SignupHandler = { email, _, _, _ -> SignupSuccess("uid-1", email, emailConfirmationRequired = true) }
        val vm = SignupViewModel(handler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)
        vm.updateEmail("reader@example.org")
        vm.updatePassword("password123")

        When("the sign-up is accepted") {
            var redirected = false
            TestScope(testDispatcher).runTest {
                vm.signup { redirected = true }
                advanceUntilIdle()
            }

            Then("the screen says where the link went, and does not open the home page as if the account worked") {
                vm.uiState.value.confirmationSentTo shouldBe "reader@example.org"
                vm.uiState.value.mailCatcherUrl shouldBe null
                vm.uiState.value.password shouldBe ""
                vm.uiState.value.isLoading.shouldBeFalse()
                redirected.shouldBeFalse()
            }
        }
    }

    Given("a stack that keeps its mails instead of sending them") {
        var lookups = 0
        val mailCatcher = MailCatcherFinder {
            lookups++
            "http://localhost:8025"
        }

        When("a sign-up that needs a confirmation is accepted") {
            val handler: SignupHandler = { email, _, _, _ -> SignupSuccess("uid-1", email, emailConfirmationRequired = true) }
            val vm = SignupViewModel(handler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, mailCatcher)
            vm.updateEmail("reader@example.org")
            TestScope(testDispatcher).runTest {
                vm.signup()
                advanceUntilIdle()
            }

            Then("the screen is told where the link is") {
                vm.uiState.value.confirmationSentTo shouldBe "reader@example.org"
                vm.uiState.value.mailCatcherUrl shouldBe "http://localhost:8025"
                vm.uiState.value.isLoading.shouldBeFalse()
            }
        }

        When("no mail is needed to open the account") {
            lookups = 0
            val vm = SignupViewModel(successHandler, noOpLoginUseCase, noOpEmailChecker, noOpUsernameChecker, mailCatcher)
            TestScope(testDispatcher).runTest {
                vm.signup()
                advanceUntilIdle()
            }

            Then("nobody asks where the mails are") {
                lookups shouldBe 0
                vm.uiState.value.confirmationSentTo shouldBe null
            }
        }
    }

    Given("the text that says where the link is") {
        Then("it names the inbox when the mail was sent") {
            whereTheLinkIs("reader@example.org", mailCatcherUrl = null) shouldBe
                "We sent a link to reader@example.org. Open it to confirm the address, then sign in."
        }

        Then("it sends the user to the computer of the demo when the mail stays there") {
            whereTheLinkIs("reader@example.org", mailCatcherUrl = "http://localhost:8025") shouldBe
                "This is a local demo: its mails stay on the computer that runs it. On that computer, open " +
                "http://localhost:8025 to find the link sent to reader@example.org, then sign in."
        }
    }

    Given("SSO signup/login succeeds") {
        val loginUseCase = UserLoginUseCase { command ->
            val provider = (command as SsoLoginCommand).provider
            LoginSuccess("Redirecting to ${provider.name} login...")
        }
        val vm = SignupViewModel(successHandler, loginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)
        vm.updateUsername("john")
        vm.updatePassword("secret")
        vm.updateEmail("john@example.com")

        var redirected = false

        When("ssoLogin is called and returns success") {
            TestScope(testDispatcher).runTest {
                vm.ssoLogin(OAuthProviderType.GOOGLE) { redirected = true }
                advanceUntilIdle()
            }

            Then("it should clear the form and invoke homeRedirectFn") {
                redirected.shouldBeTrue()
                vm.uiState.value.username.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.formError.shouldBe(null)
            }
        }
    }

    Given("SSO signup/login fails with error") {
        val loginUseCase = UserLoginUseCase { _ ->
            LoginError(listOf("Failed to initiate Google login"))
        }
        val vm = SignupViewModel(successHandler, loginUseCase, noOpEmailChecker, noOpUsernameChecker, noMailCatcher)
        var redirected = false

        When("ssoLogin is called and returns an error") {
            TestScope(testDispatcher).runTest {
                vm.ssoLogin(OAuthProviderType.GOOGLE) { redirected = true }
                advanceUntilIdle()
            }

            Then("it should set formError and not redirect") {
                redirected.shouldBeFalse()
                vm.uiState.value.formError.shouldBe("Failed to initiate Google login")
            }
        }
    }
})
