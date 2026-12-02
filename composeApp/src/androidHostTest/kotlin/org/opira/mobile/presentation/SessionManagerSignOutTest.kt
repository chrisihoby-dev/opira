package org.opira.mobile.presentation

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus.NotAuthenticated
import io.kotest.core.spec.style.BehaviorSpec
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.notifications.NotificationClient
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.services.SessionManager

class SessionManagerSignOutTest : BehaviorSpec({

    val supabaseClient = mockk<SupabaseClient>()
    val authPlugin = mockk<Auth>(relaxed = true)
    val userRepository = mockk<UserRepository>(relaxed = true)
    val globalNotifier = mockk<GlobalNotifier>(relaxed = true)
    val notificationClient = mockk<NotificationClient>(relaxed = true)

    beforeSpec {
        mockkStatic("io.github.jan.supabase.auth.AuthKt")
        every { supabaseClient.auth } returns authPlugin
        every { authPlugin.sessionStatus } returns MutableStateFlow(NotAuthenticated())
    }

    afterSpec {
        unmockkStatic("io.github.jan.supabase.auth.AuthKt")
        clearAllMocks()
    }

    Given("A SessionManager instance") {
        val testScope = CoroutineScope(Dispatchers.Unconfined)
        val sessionManager = SessionManager(
            supabase = supabaseClient,
            userRepository = userRepository,
            globalNotifier = globalNotifier,
            parentScope = testScope,
            notificationClient = notificationClient
        )

        When("signOut is called") {
            coEvery { userRepository.logout() } returns true
            coEvery { authPlugin.signOut(any()) } returns Unit

            sessionManager.signOut()

            Then("it should call userRepository.logout before supabase.auth.signOut") {
                coVerifyOrder {
                    userRepository.logout()
                    authPlugin.signOut(any())
                }
            }
        }

        When("userRepository.logout fails with an exception") {
            coEvery { userRepository.logout() } throws RuntimeException("Network timeout")

            sessionManager.signOut()

            Then("it should still invoke supabase.auth.signOut gracefully") {
                coVerify { authPlugin.signOut(any()) }
            }
        }
    }
})
