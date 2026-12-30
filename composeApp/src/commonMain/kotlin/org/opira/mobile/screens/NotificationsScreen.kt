package org.opira.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertTriangle
import compose.icons.feathericons.Bell
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.koin.compose.viewmodel.koinViewModel
import org.opira.common.notifications.Notification
import org.opira.common.notifier.MessageType
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.states.PageMessage
import org.opira.mobile.presentation.NotificationsIntent
import org.opira.mobile.presentation.NotificationsViewModel
import org.opira.mobile.presentation.agoFrom
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.successColor
import org.opira.mobile.theme.warningColor

private const val EMPTY_ICON_ALPHA = 0.3f
private const val CARD_BORDER_DP = 1
private const val UNREAD_ELEVATION_DP = 2
private const val DOT_SIZE_DP = 8
private const val DOT_OFFSET_Y_DP = 6

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(navController: NavController) {
    val viewModel = koinViewModel<NotificationsViewModel>()
    val notifications by viewModel.notifications.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val refresh = { viewModel.onIntent(NotificationsIntent.RefreshHistory) }
    // Read again every minute, so that the times stay true while the screen is open.
    val now by produceState(initialValue = Clock.System.now()) {
        while (isActive) {
            delay(1.minutes)
            value = Clock.System.now()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.onIntent(NotificationsIntent.MarkAllAsRead)
    }

    Scaffold(
        topBar = {
            OpiraDetailTopBar(
                title = "Notifications",
                onBack = { navController.popBackStack() },
            )
        }
    ) { paddingValues ->
        if (notifications.isEmpty() && uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = "Loading the notifications" })
            }
        } else if (notifications.isEmpty() && uiState.failed) {
            Box(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(Dimens.md)) {
                HistoryFailed(title = "The notifications cannot be loaded", onRetry = refresh)
            }
        } else if (notifications.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = FeatherIcons.Bell,
                        contentDescription = null,
                        modifier = Modifier.size(Dimens.iconSizeLarge),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = EMPTY_ICON_ALPHA),
                    )
                    Spacer(Modifier.height(Dimens.md))
                    Text(
                        text = "No notifications yet",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(Dimens.md),
                verticalArrangement = Arrangement.spacedBy(Dimens.sm),
            ) {
                if (uiState.failed) {
                    item { HistoryFailed(title = "Some notifications may be missing", onRetry = refresh) }
                }
                items(notifications) { notification ->
                    NotificationItem(notification, now)
                }
            }
        }
    }
}

@Composable
private fun HistoryFailed(title: String, onRetry: () -> Unit) {
    PageMessage(
        icon = FeatherIcons.AlertTriangle,
        tint = MaterialTheme.warningColor,
        title = title,
        text = "Check your connection, then try again.",
        onRetry = onRetry,
    )
}

@Composable
private fun NotificationItem(notification: Notification, now: Instant) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { },
        border = BorderStroke(CARD_BORDER_DP.dp, MaterialTheme.glassBorderColor),
        colors = CardDefaults.cardColors(
            containerColor = if (notification.isRead) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (notification.isRead) 0.dp else UNREAD_ELEVATION_DP.dp
        ),
    ) {
        Row(
            modifier = Modifier.padding(Dimens.md),
            verticalAlignment = Alignment.Top,
        ) {
            val (color, titleText) = when (notification.type) {
                MessageType.INFO -> MaterialTheme.colorScheme.primary to "Information"
                MessageType.ERROR -> MaterialTheme.colorScheme.error to "Action Required"
                MessageType.SUCCESS -> MaterialTheme.successColor to "Success"
                MessageType.WARNING -> MaterialTheme.warningColor to "Warning"
            }

            Box(
                modifier = Modifier
                    .size(DOT_SIZE_DP.dp)
                    .offset(y = DOT_OFFSET_Y_DP.dp)
                    .clip(CircleShape)
                    .background(color),
            )

            Spacer(Modifier.width(Dimens.md))

            Column {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    color = color,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(Dimens.xs))
                Text(
                    text = notification.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (notification.isRead) FontWeight.Normal else FontWeight.Medium,
                )
                Spacer(Modifier.height(Dimens.xs))
                Text(
                    text = notification.timestamp.agoFrom(now),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
