package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.opira.common.notifications.NotificationRepository
import org.opira.common.services.SessionManager
import org.opira.user.domain.core.User

sealed interface HomeIntent {
    data object Logout : HomeIntent
}

class HomeViewModel(
    private val sessionManager: SessionManager,
    notificationRepository: NotificationRepository,
) : ViewModel() {
    val connectedUser: StateFlow<User?> = sessionManager.userProfile
    val unreadNotificationsCount: StateFlow<Int> = notificationRepository.unreadCount

    fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Logout -> logout()
        }
    }

    fun logout() {
        viewModelScope.launch {
            sessionManager.signOut()
        }
    }
}
