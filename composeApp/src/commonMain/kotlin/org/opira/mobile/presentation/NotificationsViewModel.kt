package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.opira.common.notifications.Notification
import org.opira.common.notifications.NotificationRepository

/** How the last request for the history went. The notifications themselves also come live, without a request. */
data class NotificationsUiState(
    val isLoading: Boolean = false,
    /** The history did not come: what is on the screen may not be all, and an empty list means nothing. */
    val failed: Boolean = false,
)

sealed interface NotificationsIntent {
    data object MarkAllAsRead : NotificationsIntent
    data object RefreshHistory : NotificationsIntent
}

class NotificationsViewModel(
    private val notificationRepository: NotificationRepository,
) : ViewModel() {
    val notifications: StateFlow<List<Notification>> = notificationRepository.notifications

    val uiState: StateFlow<NotificationsUiState> field = MutableStateFlow(NotificationsUiState())

    private var loadJob: Job? = null

    init {
        onIntent(NotificationsIntent.RefreshHistory)
    }

    fun onIntent(intent: NotificationsIntent) {
        when (intent) {
            NotificationsIntent.MarkAllAsRead -> markAllAsRead()
            NotificationsIntent.RefreshHistory -> refreshHistory()
        }
    }

    private fun refreshHistory() {
        if (loadJob?.isActive == true) return
        uiState.update { it.copy(isLoading = true, failed = false) }
        loadJob = viewModelScope.launch {
            val loaded = notificationRepository.fetchHistory()
            uiState.update { it.copy(isLoading = false, failed = !loaded) }
        }
    }

    fun markAllAsRead() {
        viewModelScope.launch {
            notificationRepository.markAllAsRead()
        }
    }
}
