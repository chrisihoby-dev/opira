package org.opira.mobile.presentation

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.status.SessionStatus.Authenticated
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.services.SessionManager
import org.opira.user.domain.core.User

private const val USER_ID = "user-1"

private fun roles(vararg names: String) = buildJsonObject {
    putJsonArray("roles") { names.forEach { add(it) } }
}

class SessionManagerRolesTest : BehaviorSpec({
    val supabaseClient = mockk<SupabaseClient>()
    val authPlugin = mockk<Auth>(relaxed = true)

    beforeSpec {
        mockkStatic("io.github.jan.supabase.auth.AuthKt")
        every { supabaseClient.auth } returns authPlugin
    }

    afterSpec { unmockkStatic("io.github.jan.supabase.auth.AuthKt") }

    /** The profile shown to a user whose session holds [appMetadata] and [userMetadata], and whose record says "user". */
    fun profileOf(appMetadata: JsonObject?, userMetadata: JsonObject? = null): User? {
        val account = UserInfo(id = USER_ID, aud = "authenticated", appMetadata = appMetadata, userMetadata = userMetadata)
        val session = UserSession(accessToken = "a", refreshToken = "r", expiresIn = 3600, tokenType = "bearer", user = account)
        every { authPlugin.currentSessionOrNull() } returns session
        every { authPlugin.sessionStatus } returns MutableStateFlow<SessionStatus>(Authenticated(session))
        val userRepository = mockk<UserRepository>(relaxed = true)
        coEvery { userRepository.getUserById(USER_ID) } returns User(userId = USER_ID, username = "ada", roles = listOf("user"))
        val manager = SessionManager(
            supabase = supabaseClient,
            userRepository = userRepository,
            globalNotifier = mockk(relaxed = true),
            parentScope = CoroutineScope(Dispatchers.Unconfined),
            notificationClient = mockk(relaxed = true),
        )
        return manager.userProfile.value.also { manager.stop() }
    }

    Given("an admin whose stored record does not say so") {
        val profile = profileOf(roles("admin", "user")).shouldNotBeNull()

        Then("their profile has the roles of the session, and the rest of the record") {
            profile.roles shouldBe listOf("admin", "user")
            profile.username shouldBe "ada"
        }
    }

    Given("a user who wrote a role in their own data") {
        Then("it counts for nothing") {
            profileOf(appMetadata = null, userMetadata = roles("admin")).shouldNotBeNull().roles shouldBe emptyList()
        }
    }

    Given("a session whose roles are not a list of names") {
        Then("no role is made up") {
            val odd = buildJsonObject { put("roles", "admin") }
            profileOf(odd).shouldNotBeNull().roles shouldBe emptyList()
        }
    }
})
