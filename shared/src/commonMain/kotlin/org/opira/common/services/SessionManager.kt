package org.opira.common.services

import co.touchlab.kermit.Logger
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus.Authenticated
import io.github.jan.supabase.auth.status.SessionStatus.Initializing
import io.github.jan.supabase.auth.status.SessionStatus.NotAuthenticated
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.user.domain.core.User
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.notifier.MessageType
import org.opira.common.notifications.NotificationClient

private const val MAX_SESSION_POLL_ATTEMPTS = 10
private const val SESSION_POLL_DELAY_MS = 50L
private const val MAX_PROFILE_FETCH_ATTEMPTS = 4
private const val PROFILE_FETCH_BASE_DELAY_MS = 500L

/**
 * Centralized manager for handling user sessions and authentication state.
 *
 * Observes Supabase auth status and fetches the corresponding [User] when authenticated.
 * Exposes reactive [userProfile] and [isSessionLoading] flows.
 * Uses Kotlin 2.1 explicit backing fields.
 */
class SessionManager(
    private val supabase: SupabaseClient,
    private val userRepository: UserRepository,
    private val globalNotifier: GlobalNotifier,
    parentScope: CoroutineScope,
    private val notificationClient: NotificationClient
) {
    private val sessionJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + sessionJob)
    private val logger = Logger.withTag("SessionManager")

    val userProfile: StateFlow<User?> field = MutableStateFlow<User?>(null)
    val isSessionLoading: StateFlow<Boolean> field = MutableStateFlow(true)

    init {
        observeSessionStatus()
    }

    private fun observeSessionStatus() {
        scope.launch {
            supabase.auth.sessionStatus.collectLatest { status ->
                when (status) {
                    is Authenticated -> {
                        isSessionLoading.value = true
                        var attempts = 0
                        while (supabase.auth.currentSessionOrNull() == null && attempts < MAX_SESSION_POLL_ATTEMPTS) {
                            delay(SESSION_POLL_DELAY_MS)
                            attempts++
                        }
                        notificationClient.connect()
                        fetchUserProfile(status.session.user?.id)
                    }

                    is NotAuthenticated -> {
                        userProfile.value = null
                        isSessionLoading.value = false
                        notificationClient.disconnect()
                    }

                    is Initializing -> {
                        isSessionLoading.value = true
                    }

                    else -> {}
                }
            }
        }
    }

    /**
     * Manually triggers a refresh of the user profile from the backend.
     */
    suspend fun refreshProfile() {
        val userId = supabase.auth.currentSessionOrNull()?.user?.id
        fetchUserProfile(userId)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchUserProfile(userId: String?) {
        if (userId == null) {
            userProfile.value = null
            isSessionLoading.value = false
            return
        }

        var foundUser: User? = null
        var attempts = 0

        while (attempts < MAX_PROFILE_FETCH_ATTEMPTS && foundUser == null) {
            try {
                when (val response = userRepository.getUserById(userId)) {
                    is User -> {
                        foundUser = response
                        break
                    }
                    else -> {
                        logger.i { "Attempt ${attempts + 1}: profile for $userId not ready yet ($response), retrying..." }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Attempt ${attempts + 1} failed to fetch profile for userId: $userId" }
            }

            attempts++
            if (attempts < MAX_PROFILE_FETCH_ATTEMPTS) {
                delay(PROFILE_FETCH_BASE_DELAY_MS * attempts)
            }
        }

        if (foundUser != null) {
            userProfile.value = foundUser
        } else {
            logger.e { "Failed to fetch user profile after $MAX_PROFILE_FETCH_ATTEMPTS attempts for userId: $userId" }
            userProfile.value = null
            globalNotifier.showMessage("Failed to load user profile. Please try logging in again.", MessageType.ERROR)
        }

        isSessionLoading.value = false
    }

    /**
     * Clears the current session.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun signOut() {
        userProfile.value?.userId?.let {
            try {
                userRepository.updateNotificationSettings(
                    UpdateNotificationSettingsPayload(
                        fcmToken = null,
                        isPushEnabled = true,
                        platform = "android",
                        clearToken = true
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Failed to clear push token during sign out" }
            }
        }
        try {
            userRepository.logout()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to revoke token on backend during sign out" }
        }
        supabase.auth.signOut()
    }

    /**
     * Stops session observation and cancels manager-owned coroutines.
     */
    fun stop() {
        sessionJob.cancel()
    }
}
