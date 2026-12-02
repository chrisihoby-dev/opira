package org.opira.mobile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.opira.common.notifications.Notification
import org.opira.common.notifications.NotificationRepository

sealed interface NotificationsIntent {
    data object MarkAllAsRead : NotificationsIntent
    data object RefreshHistory : NotificationsIntent
}

class NotificationsViewModel(
    private val notificationRepository: NotificationRepository,
) : ViewModel() {
    val notifications: StateFlow<List<Notification>> = notificationRepository.notifications

    init {
        onIntent(NotificationsIntent.RefreshHistory)
    }

    fun onIntent(intent: NotificationsIntent) {
        when (intent) {
            NotificationsIntent.MarkAllAsRead -> markAllAsRead()
            NotificationsIntent.RefreshHistory -> {
                viewModelScope.launch {
                    notificationRepository.fetchHistory()
                }
            }
        }
    }

    fun markAllAsRead() {
        viewModelScope.launch {
            notificationRepository.markAllAsRead()
        }
    }
}
