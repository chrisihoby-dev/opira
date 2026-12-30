package org.opira.mobile.components.banners

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.AlertCircle
import compose.icons.feathericons.AlertTriangle
import compose.icons.feathericons.CheckCircle
import compose.icons.feathericons.Info
import compose.icons.feathericons.X
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.opira.common.notifier.GlobalMessage
import org.opira.common.notifier.MessageType
import org.opira.mobile.theme.successColor
import org.opira.mobile.theme.successContainerColor
import org.opira.mobile.theme.warningColor
import org.opira.mobile.theme.warningContainerColor

private const val SHOWN_FOR_MILLIS = 3000L

@Composable
fun GlobalBanner(globalMessage: GlobalMessage?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var currentMessage by remember { mutableStateOf<GlobalMessage?>(null) }

    LaunchedEffect(globalMessage) {
        if (globalMessage != null) {
            currentMessage = globalMessage
        }
    }

    AnimatedVisibility(
        visible = globalMessage != null,
        modifier = modifier,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut()
    ) {
        currentMessage?.let { message ->
            val accessibility = LocalAccessibilityManager.current
            LaunchedEffect(message.id) {
                delay(shownFor(message, accessibility))
                onDismiss()
            }

            GlobalBannerContent(
                message = message,
                onDismiss = onDismiss
            )
        }
    }
}

/** The phone can ask for more time, for someone who reads slowly or listens to the screen. */
private fun shownFor(message: GlobalMessage, accessibility: AccessibilityManager?): Duration =
    accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = SHOWN_FOR_MILLIS,
        containsIcons = true,
        containsText = true,
        containsControls = message.isDismissible,
    )?.milliseconds ?: SHOWN_FOR_MILLIS.milliseconds

@Composable
private fun GlobalBannerContent(message: GlobalMessage, onDismiss: () -> Unit) {
    val style = bannerStyle(message.type)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .systemBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = style.backgroundColor,
        contentColor = style.contentColor,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = style.leadingIcon,
                contentDescription = null,
                tint = style.contentColor,
                modifier = Modifier.size(20.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Text(
                text = message.text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (message.isDismissible) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = FeatherIcons.X,
                        contentDescription = "Close",
                        tint = style.contentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
    }
}

private data class BannerStyle(
    val backgroundColor: Color,
    val contentColor: Color,
    val leadingIcon: ImageVector
)

@Composable
private fun bannerStyle(type: MessageType): BannerStyle {
    val colorScheme = MaterialTheme.colorScheme
    return when (type) {
        MessageType.ERROR -> BannerStyle(
            backgroundColor = colorScheme.errorContainer,
            contentColor = colorScheme.onErrorContainer,
            leadingIcon = FeatherIcons.AlertCircle
        )
        MessageType.SUCCESS -> BannerStyle(
            backgroundColor = MaterialTheme.successContainerColor,
            contentColor = MaterialTheme.successColor,
            leadingIcon = FeatherIcons.CheckCircle
        )
        MessageType.WARNING -> BannerStyle(
            backgroundColor = MaterialTheme.warningContainerColor,
            contentColor = MaterialTheme.warningColor,
            leadingIcon = FeatherIcons.AlertTriangle
        )
        MessageType.INFO -> BannerStyle(
            backgroundColor = colorScheme.primaryContainer,
            contentColor = colorScheme.onPrimaryContainer,
            leadingIcon = FeatherIcons.Info
        )
    }
}
