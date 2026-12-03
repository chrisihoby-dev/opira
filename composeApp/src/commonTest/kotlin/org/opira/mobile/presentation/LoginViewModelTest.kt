package org.opira.mobile.presentation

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
import org.opira.user.application.ports.inbound.auth.UserLoginUseCase
import org.opira.user.domain.core.LoginError
import org.opira.user.domain.core.LoginErrorSource
import org.opira.user.domain.core.LoginSuccess
import org.opira.user.domain.core.OAuthProviderType
import org.opira.user.domain.core.SsoLoginCommand
import org.opira.user.domain.core.StandardLoginCommand

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest : BehaviorSpec({

    val testDispatcher = StandardTestDispatcher()

    beforeSpec {
        Dispatchers.setMain(testDispatcher)
    }

    afterSpec {
        Dispatchers.resetMain()
    }

    Given("A freshly created LoginViewModel") {
        val vm = LoginViewModel(loginUseCase = { _ -> LoginSuccess("ok") })

        Then("initial uiState should have empty email, empty password, no error and password hidden") {
            vm.uiState.value.email.shouldBe("")
            vm.uiState.value.password.shouldBe("")
            vm.uiState.value.errorMessage.shouldBe(null)
            vm.uiState.value.hidePwd.shouldBeTrue()
        }
    }

    Given("A LoginViewModel for an auth server without a Google provider") {
        val vm = LoginViewModel(loginUseCase = { _ -> LoginSuccess("ok") }, googleSignInEnabled = false)

        Then("the Google button is off from the start, so the user never meets a button that only fails") {
            vm.uiState.value.googleSignInEnabled.shouldBeFalse()
        }

        When("the user types and the form is cleared") {
            vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
            vm.onIntent(LoginIntent.ClearForm)

            Then("it stays off: clearing the form never switches the Google button back on") {
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.googleSignInEnabled.shouldBeFalse()
            }
        }
    }

    Given("A LoginViewModel built the usual way") {
        val vm = LoginViewModel(loginUseCase = { _ -> LoginSuccess("ok") })

        Then("Google sign-in is offered, as before") {
            vm.uiState.value.googleSignInEnabled.shouldBeTrue()
        }
    }

    Given("Updating fields via MVI intents") {
        val vm = LoginViewModel(loginUseCase = { _ -> LoginSuccess("ok") })

        When("UpdateEmail intent is dispatched") {
            vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
            Then("email should update in uiState") {
                vm.uiState.value.email.shouldBe("user@example.com")
            }
        }

        When("UpdatePassword intent is dispatched") {
            vm.onIntent(LoginIntent.UpdatePassword("secret"))
            Then("password should update in uiState") {
                vm.uiState.value.password.shouldBe("secret")
            }
        }

        When("TogglePasswordVisibility intent is dispatched twice") {
            val initial = vm.uiState.value.hidePwd
            vm.onIntent(LoginIntent.TogglePasswordVisibility)
            Then("it should flip to the opposite value") {
                vm.uiState.value.hidePwd.shouldBe(!initial)
            }
            And("toggling again restores the original value") {
                vm.onIntent(LoginIntent.TogglePasswordVisibility)
                vm.uiState.value.hidePwd.shouldBe(initial)
            }
        }
    }

    Given("Clearing the form") {
        val vm = LoginViewModel(loginUseCase = { _ -> LoginSuccess("ok") })
        vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        vm.onIntent(LoginIntent.UpdatePassword("secret"))
        vm.onIntent(LoginIntent.TogglePasswordVisibility)

        When("ClearForm intent is dispatched") {
            vm.onIntent(LoginIntent.ClearForm)

            Then("all fields reset to defaults") {
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.errorMessage.shouldBe(null)
                vm.uiState.value.hidePwd.shouldBeTrue()
            }
        }
    }

    Given("Logging in successfully") {
        val loginUseCase = UserLoginUseCase { command ->
            val email = (command as StandardLoginCommand).email
            LoginSuccess("$email logged in successfully")
        }
        val vm = LoginViewModel(loginUseCase)
        vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        vm.onIntent(LoginIntent.UpdatePassword("secret"))

        var redirected = false

        When("login is called and the usecase returns success") {
            TestScope(testDispatcher).runTest {
                vm.login { redirected = true }
                advanceUntilIdle()
            }

            Then("it should clear the form and call the redirect function") {
                redirected.shouldBeTrue()
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.errorMessage.shouldBe(null)
                vm.uiState.value.hidePwd.shouldBeTrue()
            }
        }
    }

    Given("Logging in with an error (single message)") {
        val loginUseCase = UserLoginUseCase { _ -> LoginError(listOf("Invalid credentials")) }
        val vm = LoginViewModel(loginUseCase)
        vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        vm.onIntent(LoginIntent.UpdatePassword("wrong"))
        vm.onIntent(LoginIntent.TogglePasswordVisibility)

        var redirected = false

        When("login is called and the usecase returns an error") {
            TestScope(testDispatcher).runTest {
                vm.login { redirected = true }
                advanceUntilIdle()
            }

            Then("it should set the error message, not clear the fields, and not redirect") {
                redirected.shouldBeFalse()
                vm.uiState.value.errorMessage.shouldBe("Invalid credentials")
                vm.uiState.value.email.shouldBe("user@example.com")
                vm.uiState.value.password.shouldBe("wrong")
                vm.uiState.value.hidePwd.shouldBeFalse()
            }
        }
    }

    Given("Logging in while the auth server cannot be reached") {
        val unreachable = "Cannot reach the server. Check your connection and try again."
        val loginUseCase = UserLoginUseCase { _ -> LoginError(listOf(unreachable), LoginErrorSource.NETWORK_ERROR) }
        val vm = LoginViewModel(loginUseCase)
        vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        vm.onIntent(LoginIntent.UpdatePassword("secret"))

        When("SubmitLogin intent is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(LoginIntent.SubmitLogin)
                advanceUntilIdle()
            }

            Then("the network message reaches the screen with a network source, which outlines no field") {
                vm.uiState.value.errorMessage.shouldBe(unreachable)
                vm.uiState.value.errorSource.shouldBe(LoginErrorSource.NETWORK_ERROR)
                vm.uiState.value.email.shouldBe("user@example.com")
                vm.uiState.value.password.shouldBe("secret")
                vm.uiState.value.isLoading.shouldBeFalse()
            }
        }
    }

    Given("Logging in with multiple error messages") {
        val errors = listOf("Email is required", "Password is too short")
        val loginUseCase = UserLoginUseCase { _ -> LoginError(errors) }
        val vm = LoginViewModel(loginUseCase)

        When("SubmitLogin intent is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(LoginIntent.SubmitLogin)
                advanceUntilIdle()
            }

            Then("it should join errors with newline characters") {
                vm.uiState.value.errorMessage.shouldBe(errors.joinToString("\n"))
            }
        }
    }

    Given("SSO login succeeds") {
        val loginUseCase = UserLoginUseCase { command ->
            val provider = (command as SsoLoginCommand).provider
            LoginSuccess("Redirecting to ${provider.name} login...")
        }
        val vm = LoginViewModel(loginUseCase)
        vm.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        vm.onIntent(LoginIntent.UpdatePassword("secret"))

        var redirected = false

        When("ssoLogin is called and returns success") {
            TestScope(testDispatcher).runTest {
                vm.ssoLogin(OAuthProviderType.GOOGLE) { redirected = true }
                advanceUntilIdle()
            }

            Then("it should clear the form and invoke homeRedirectFn") {
                redirected.shouldBeTrue()
                vm.uiState.value.email.shouldBe("")
                vm.uiState.value.password.shouldBe("")
                vm.uiState.value.errorMessage.shouldBe(null)
            }
        }
    }

    Given("SSO login fails with an error") {
        val loginUseCase = UserLoginUseCase { _ ->
            LoginError(listOf("Failed to initiate Google login"))
        }
        val vm = LoginViewModel(loginUseCase)
        var redirected = false

        When("ssoLogin is called and returns an error") {
            TestScope(testDispatcher).runTest {
                vm.ssoLogin(OAuthProviderType.GOOGLE) { redirected = true }
                advanceUntilIdle()
            }

            Then("it should update errorMessage and not redirect") {
                redirected.shouldBeFalse()
                vm.uiState.value.errorMessage.shouldBe("Failed to initiate Google login")
            }
        }
    }
})
