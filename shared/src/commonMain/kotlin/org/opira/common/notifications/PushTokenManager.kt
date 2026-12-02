package org.opira.common.notifications

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.opira.common.adapters.outbound.user.UserRepository
import org.opira.common.adapters.outbound.user.dtos.UpdateNotificationSettingsPayload
import org.opira.common.services.SessionManager
import org.opira.user.domain.core.NotificationSettingsResponse

/**
 * A multiplatform service responsible for sending the device's push notification token
 * (FCM or APNs) to the backend.
 * This isolates the network logic from the platform-specific OS services.
 */
class PushTokenManager(
    private val userRepository: UserRepository,
    private val sessionManager: SessionManager,
    private val appScope: CoroutineScope
) {
    private val logger = Logger.withTag("PushTokenManager")

    // Cache the latest token received from the OS
    private val latestToken = MutableStateFlow<Pair<String, String>?>(null)
    private val _isPushEnabled = MutableStateFlow(true)
    val isPushEnabled: StateFlow<Boolean> = _isPushEnabled.asStateFlow()

    init {
        observeSession()
    }

    private fun observeSession() {
        appScope.launch {
            // Whenever the user profile becomes available (login/restore session),
            // check if we have a token that needs registration.
            sessionManager.userProfile.collectLatest { profile ->
                if (profile != null) {
                    latestToken.value?.let { (token, platform) ->
                        logger.i { "User authenticated. Registering cached push token..." }
                        performRegistration(token, platform, _isPushEnabled.value)
                    }
                }
            }
        }
    }

    /**
     * Cache the token and attempt registration if authenticated.
     */
    fun registerToken(token: String, platform: String) {
        latestToken.value = token to platform

        if (sessionManager.userProfile.value != null) {
            performRegistration(token, platform, _isPushEnabled.value)
        } else {
            logger.i { "Token received but user not authenticated. Caching for later..." }
        }
    }

    private fun performRegistration(token: String, platform: String, isPushEnabled: Boolean = true) {
        appScope.launch {
            logger.d { "Sending push token to backend for $platform" }
            userRepository.updateNotificationSettings(
                UpdateNotificationSettingsPayload(
                    fcmToken = token,
                    platform = platform,
                    isPushEnabled = isPushEnabled
                )
            )
        }
    }

    /**
     * Updates only the push enabled toggle, but includes the cached token if available.
     */
    suspend fun updatePushEnabled(enabled: Boolean): NotificationSettingsResponse {
        _isPushEnabled.value = enabled
        val (token, platform) = latestToken.value ?: (null to "android")
        return userRepository.updateNotificationSettings(
            UpdateNotificationSettingsPayload(
                fcmToken = token,
                platform = platform,
                isPushEnabled = enabled
            )
        )
    }
}
