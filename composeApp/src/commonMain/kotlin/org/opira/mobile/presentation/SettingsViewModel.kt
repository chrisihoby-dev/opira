package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.common.notifications.PushTokenManager
import org.opira.common.services.SessionManager
import org.opira.mobile.theme.ThemeManager
import org.opira.mobile.theme.ThemeMode
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.User

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val isDarkMode: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val isUpdatingNotifications: Boolean = false,
    val isLoggingOut: Boolean = false,
    /** Opira's version, shown on the screen; blank when the platform did not provide it. */
    val appVersion: String = "",
)

sealed interface SettingsIntent {
    data class SetThemeMode(val mode: ThemeMode) : SettingsIntent
    data object ToggleDarkMode : SettingsIntent
    data object ToggleNotifications : SettingsIntent
    data object Logout : SettingsIntent
}

sealed interface SettingsEffect {
    data class ShowSnackbar(val message: String) : SettingsEffect
    data object NavigateToLogin : SettingsEffect
}

class SettingsViewModel(
    private val sessionManager: SessionManager,
    private val pushTokenManager: PushTokenManager,
    private val themeManager: ThemeManager,
    appVersion: String = "",
) : ViewModel() {

    val userProfile: StateFlow<User?> = sessionManager.userProfile

    val uiState: StateFlow<SettingsUiState> field = MutableStateFlow(
        SettingsUiState(
            themeMode = themeManager.themeMode.value,
            isDarkMode = themeManager.themeMode.value == ThemeMode.DARK,
            notificationsEnabled = pushTokenManager.isPushEnabled.value,
            appVersion = appVersion,
        )
    )

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            themeManager.themeMode.collect { mode ->
                uiState.update {
                    it.copy(
                        themeMode = mode,
                        isDarkMode = mode == ThemeMode.DARK,
                    )
                }
            }
        }
        viewModelScope.launch {
            pushTokenManager.isPushEnabled.collect { enabled ->
                uiState.update { it.copy(notificationsEnabled = enabled) }
            }
        }
    }

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.SetThemeMode -> setThemeMode(intent.mode)
            SettingsIntent.ToggleDarkMode -> toggleDarkMode()
            SettingsIntent.ToggleNotifications -> toggleNotifications()
            SettingsIntent.Logout -> logout()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        themeManager.setThemeMode(mode)
    }

    fun toggleDarkMode() {
        val nextMode = if (uiState.value.isDarkMode) ThemeMode.LIGHT else ThemeMode.DARK
        themeManager.setThemeMode(nextMode)
    }

    fun toggleNotifications() {
        if (sessionManager.userProfile.value == null) {
            _effects.trySend(SettingsEffect.ShowSnackbar("Sign in to manage push notifications"))
            return
        }

        val target = !uiState.value.notificationsEnabled
        viewModelScope.launch {
            uiState.update { it.copy(isUpdatingNotifications = true) }
            when (val response = pushTokenManager.updatePushEnabled(target)) {
                is NotificationSettingsSuccess -> {
                    uiState.update {
                        it.copy(
                            notificationsEnabled = target,
                            isUpdatingNotifications = false,
                        )
                    }
                    _effects.send(
                        SettingsEffect.ShowSnackbar(
                            if (target) "Push notifications enabled" else "Push notifications disabled"
                        )
                    )
                }

                is NotificationSettingsError -> {
                    uiState.update { it.copy(isUpdatingNotifications = false) }
                    _effects.send(
                        SettingsEffect.ShowSnackbar("Failed to update notifications: ${response.message}")
                    )
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            uiState.update { it.copy(isLoggingOut = true) }
            try {
                sessionManager.signOut()
                _effects.send(SettingsEffect.NavigateToLogin)
            } finally {
                uiState.update { it.copy(isLoggingOut = false) }
            }
        }
    }
}
