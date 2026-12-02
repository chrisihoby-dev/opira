package org.opira.book.adapters.outbound.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.admin.AdminApi
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import org.opira.bookapi.application.adapters.outbound.auth.SupabaseAuthRepository
import org.opira.user.domain.core.SignupError
import org.opira.user.domain.core.SignupSuccess

class SupabaseAuthRepositoryTest : BehaviorSpec({

    Given("a SupabaseAuthRepository with mocked Supabase client and Auth admin API") {
        val supabaseClient = mockk<SupabaseClient>()
        val authPlugin = mockk<Auth>()
        val adminApi = mockk<AdminApi>()

        // Mock the extension property SupabaseClient.auth
        mockkStatic("io.github.jan.supabase.auth.AuthKt")
        every { supabaseClient.auth } returns authPlugin
        every { authPlugin.admin } returns adminApi

        val repository = SupabaseAuthRepository(supabaseClient)

        // Reset call counters between tests to avoid cross-test interference
        beforeTest {
            io.mockk.clearMocks(adminApi)
        }

        afterSpec {
            unmockkStatic("io.github.jan.supabase.auth.AuthKt")
            clearAllMocks()
        }

        When("signUp succeeds and user is created and email confirmed") {
            Then("it should return SignupSuccess and call updateUserById with the created user id") {
                runTest {
                    val createdUser = mockk<UserInfo> {
                        every { id } returns "user-123"
                    }
                    coEvery { adminApi.createUserWithEmail(any()) } returns createdUser
                    // updateUserById returns updated UserInfo in supabase-kt; but we don't use it here
                    coEvery { adminApi.updateUserById("user-123", any()) } returns createdUser

                    val result =
                        repository.signUp("test@example.com", "testuser", "password123", listOf("user", "admin"))

                    result shouldBe SignupSuccess(userId = "user-123", email = "test@example.com")

                    coVerify(exactly = 1) { adminApi.createUserWithEmail(any()) }
                    coVerify(exactly = 1) { adminApi.updateUserById("user-123", any()) }
                }
            }
        }

        When("createUserWithEmail throws an exception") {
            Then("it should return SignupError with the exception message and not call updateUserById") {
                runTest {
                    coEvery { adminApi.createUserWithEmail(any()) } throws RuntimeException("creation failed")

                    val result = repository.signUp("fail@example.com", "failuser", "password", listOf("user"))

                    result shouldBe SignupError(listOf("creation failed"))

                    coVerify(exactly = 1) { adminApi.createUserWithEmail(any()) }
                    coVerify(exactly = 0) { adminApi.updateUserById(any(), any()) }
                }
            }
        }

        When("updateUserById throws an exception after user creation") {
            Then("it should return SignupError with the exception message") {
                runTest {
                    val createdUser = mockk<UserInfo> {
                        every { id } returns "user-456"
                    }
                    coEvery { adminApi.createUserWithEmail(any()) } returns createdUser
                    coEvery { adminApi.updateUserById("user-456", any()) } throws IllegalStateException("update failed")

                    val result = repository.signUp("user2@example.com", "user2", "password", listOf("user"))

                    result shouldBe SignupError(listOf("update failed"))

                    coVerify(exactly = 1) { adminApi.createUserWithEmail(any()) }
                    coVerify(exactly = 1) { adminApi.updateUserById("user-456", any()) }
                }
            }
        }

        When("an exception with null message is thrown during sign up") {
            Then("it should return SignupError with 'Unknown error'") {
                runTest {
                    coEvery { adminApi.createUserWithEmail(any()) } throws Exception()

                    val result = repository.signUp("user3@example.com", "user3", "password", listOf("user"))

                    result shouldBe SignupError(listOf("Unknown error"))
                }
            }
        }
    }
})
