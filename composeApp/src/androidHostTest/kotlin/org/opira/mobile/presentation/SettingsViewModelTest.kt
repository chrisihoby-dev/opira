package org.opira.mobile.presentation

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.opira.common.notifications.PushTokenManager
import org.opira.common.services.SessionManager
import org.opira.mobile.platform.InMemoryPreferenceStorage
import org.opira.mobile.theme.ThemeManager
import org.opira.mobile.theme.ThemeMode
import org.opira.user.domain.core.Email
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.User
import org.opira.user.domain.core.UserNotificationSettings

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest : BehaviorSpec({

    val testDispatcher = StandardTestDispatcher()

    beforeSpec {
        Dispatchers.setMain(testDispatcher)
    }

    afterSpec {
        Dispatchers.resetMain()
    }

    Given("A freshly created SettingsViewModel with default preferences") {
        val storage = InMemoryPreferenceStorage()
        val themeManager = ThemeManager(storage)
        val mockSessionManager = mockk<SessionManager>()
        val mockPushTokenManager = mockk<PushTokenManager>(relaxed = true)

        every { mockSessionManager.userProfile } returns MutableStateFlow(null)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)

        val vm = SettingsViewModel(mockSessionManager, mockPushTokenManager, themeManager)

        Then("notificationsEnabled should be false by default") {
            vm.uiState.value.notificationsEnabled.shouldBeFalse()
        }

        And("themeMode should be SYSTEM by default") {
            vm.uiState.value.themeMode.shouldBe(ThemeMode.SYSTEM)
        }

        And("no version is shown when the platform gave none") {
            vm.uiState.value.appVersion shouldBe ""
        }
    }

    Given("A SettingsViewModel built with the app's version") {
        val mockSessionManager = mockk<SessionManager>()
        val mockPushTokenManager = mockk<PushTokenManager>(relaxed = true)

        every { mockSessionManager.userProfile } returns MutableStateFlow(null)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)

        val vm = SettingsViewModel(
            sessionManager = mockSessionManager,
            pushTokenManager = mockPushTokenManager,
            themeManager = ThemeManager(InMemoryPreferenceStorage()),
            appVersion = "2.1.0",
        )

        Then("the state carries that version for the About section") {
            vm.uiState.value.appVersion shouldBe "2.1.0"
        }
    }

    Given("Changing theme preferences via MVI intents") {
        val storage = InMemoryPreferenceStorage()
        val themeManager = ThemeManager(storage)
        val mockSessionManager = mockk<SessionManager>()
        val mockPushTokenManager = mockk<PushTokenManager>(relaxed = true)

        every { mockSessionManager.userProfile } returns MutableStateFlow(null)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)

        val vm = SettingsViewModel(mockSessionManager, mockPushTokenManager, themeManager)

        When("SetThemeMode(DARK) is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.SetThemeMode(ThemeMode.DARK))
                advanceUntilIdle()
            }

            Then("uiState themeMode should be DARK") {
                vm.uiState.value.themeMode.shouldBe(ThemeMode.DARK)
            }

            And("preference storage should persist DARK") {
                storage.getString("opira_theme_mode").shouldBe("DARK")
            }
        }

        When("ToggleDarkMode intent is dispatched from DARK") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.ToggleDarkMode(isDarkNow = true))
                advanceUntilIdle()
            }

            Then("uiState themeMode should toggle to LIGHT") {
                vm.uiState.value.themeMode.shouldBe(ThemeMode.LIGHT)
            }

            And("preference storage should persist LIGHT") {
                storage.getString("opira_theme_mode").shouldBe("LIGHT")
            }
        }

        When("the switch is used while the app follows a phone that is dark") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.SetThemeMode(ThemeMode.SYSTEM))
                vm.onIntent(SettingsIntent.ToggleDarkMode(isDarkNow = true))
                advanceUntilIdle()
            }

            Then("the app becomes light, not dark again") {
                vm.uiState.value.themeMode.shouldBe(ThemeMode.LIGHT)
            }
        }
    }

    Given("Toggling push notifications when user is NOT authenticated") {
        val storage = InMemoryPreferenceStorage()
        val themeManager = ThemeManager(storage)
        val mockSessionManager = mockk<SessionManager>()
        val mockPushTokenManager = mockk<PushTokenManager>(relaxed = true)

        every { mockSessionManager.userProfile } returns MutableStateFlow(null)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)

        val vm = SettingsViewModel(mockSessionManager, mockPushTokenManager, themeManager)

        When("ToggleNotifications intent is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.ToggleNotifications)
                advanceUntilIdle()
            }

            Then("notificationsEnabled should remain false") {
                vm.uiState.value.notificationsEnabled.shouldBeFalse()
            }

            And("effect should prompt user to sign in") {
                TestScope(testDispatcher).runTest {
                    val effect = vm.effects.first()
                    effect shouldBe SettingsEffect.ShowSnackbar("Sign in to manage push notifications")
                }
            }
        }
    }

    Given("Toggling push notifications when user IS authenticated") {
        val storage = InMemoryPreferenceStorage()
        val themeManager = ThemeManager(storage)
        val mockSessionManager = mockk<SessionManager>()
        val mockPushTokenManager = mockk<PushTokenManager>()

        val testUser = User(userId = "user-123", email = Email.of("reader@opira.org"), username = "reader")
        every { mockSessionManager.userProfile } returns MutableStateFlow(testUser)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)
        coEvery { mockPushTokenManager.updatePushEnabled(true) } returns NotificationSettingsSuccess(
            UserNotificationSettings(userId = "user-123", isPushEnabled = true)
        )

        val vm = SettingsViewModel(mockSessionManager, mockPushTokenManager, themeManager)

        When("ToggleNotifications intent is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.ToggleNotifications)
                advanceUntilIdle()
            }

            Then("notificationsEnabled should become true") {
                vm.uiState.value.notificationsEnabled.shouldBeTrue()
            }

            And("pushTokenManager should be called with true") {
                coVerify(exactly = 1) { mockPushTokenManager.updatePushEnabled(true) }
            }
        }
    }

    Given("Logging out via MVI intent") {
        val storage = InMemoryPreferenceStorage()
        val themeManager = ThemeManager(storage)
        val mockSessionManager = mockk<SessionManager>(relaxed = true)
        val mockPushTokenManager = mockk<PushTokenManager>(relaxed = true)

        every { mockSessionManager.userProfile } returns MutableStateFlow(null)
        every { mockPushTokenManager.isPushEnabled } returns MutableStateFlow(false)

        val vm = SettingsViewModel(mockSessionManager, mockPushTokenManager, themeManager)

        When("Logout intent is dispatched") {
            TestScope(testDispatcher).runTest {
                vm.onIntent(SettingsIntent.Logout)
                advanceUntilIdle()
            }

            Then("sessionManager.signOut should be called") {
                coVerify(exactly = 1) { mockSessionManager.signOut() }
            }

            And("NavigateToLogin effect should be emitted") {
                TestScope(testDispatcher).runTest {
                    val effect = vm.effects.first()
                    effect shouldBe SettingsEffect.NavigateToLogin
                }
            }
        }
    }
})
