package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.opira.common.services.SessionManager
import org.opira.user.domain.core.User

sealed interface AccountIntent {
    data object RefreshProfile : AccountIntent
    data object Logout : AccountIntent
}

/**
 * ViewModel for the Account screen, exposing detailed user profile information via MVI.
 */
class AccountViewModel(
    private val sessionManager: SessionManager,
) : ViewModel() {

    val userProfile: StateFlow<User?> = sessionManager.userProfile
    val isLoading: StateFlow<Boolean> = sessionManager.isSessionLoading

    fun onIntent(intent: AccountIntent) {
        when (intent) {
            AccountIntent.RefreshProfile -> refresh()
            AccountIntent.Logout -> logout()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            sessionManager.refreshProfile()
        }
    }

    fun logout() {
        viewModelScope.launch {
            sessionManager.signOut()
        }
    }
}
