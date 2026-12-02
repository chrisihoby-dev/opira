package org.opira.mobile.components.bar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import compose.icons.FeatherIcons
import compose.icons.feathericons.ArrowLeft
import compose.icons.feathericons.Bell
import compose.icons.feathericons.LogIn
import compose.icons.feathericons.MessageCircle
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.opira_logo
import org.jetbrains.compose.resources.painterResource
import org.opira.mobile.theme.OpiraBrandColors
import org.opira.mobile.theme.brandGradient
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.glassSurfaceColor

private const val THRESHOLD = 99
private const val LOGO_BADGE_SIZE_DP = 32
private const val LOGO_INNER_PAD_DP = 3
private const val LOGO_BORDER_WIDTH_DP = 1
private const val LOGO_GAP_DP = 10
private const val BACK_BUTTON_SIZE_DP = 38
private const val BACK_ICON_SIZE_DP = 18
private const val BACK_BORDER_WIDTH_DP = 1
private const val BACK_BUTTON_PAD_DP = 4
private const val ACTION_BUTTON_SIZE_DP = 38
private const val ACTION_ICON_SIZE_DP = 18
private const val ACTION_BORDER_WIDTH_DP = 1
private const val AVATAR_CHIP_RADIUS_DP = 20
private const val AVATAR_CIRCLE_SIZE_DP = 26
private const val AVATAR_BORDER_WIDTH_DP = 1
private const val AVATAR_PAD_HORIZ_DP = 8
private const val AVATAR_PAD_VERT_DP = 4
private const val AVATAR_GAP_DP = 6
private const val LOGIN_BUTTON_HEIGHT_DP = 34
private const val LOGIN_BUTTON_RADIUS_DP = 18
private const val LOGIN_BORDER_WIDTH_DP = 1
private const val LOGIN_ICON_SIZE_DP = 16
private const val LOGIN_PAD_HORIZ_DP = 12
private const val LOGIN_GAP_DP = 6
private const val ACTIONS_GAP_DP = 6
private const val TITLE_LETTER_SPACING_SP = 0.5

/**
 * Polished glassmorphic Top App Bar for root discovery and stack screens.
 * Features official logo framing in a frosted glass badge, interactive user avatar chip,
 * unread notification bell with ambient badge, and smooth hairline border separation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    username: String?,
    onLogin: () -> Unit,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    unreadMessagesCount: Int = 0,
    unreadNotificationsCount: Int = 0,
    onMessagesClick: (() -> Unit)? = null,
    onNotificationsClick: (() -> Unit)? = null,
    onProfileClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val borderColor = MaterialTheme.glassBorderColor

    TopAppBar(
        modifier = modifier.drawBehind {
            drawLine(
                color = borderColor,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx(),
            )
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!showBack) {
                    Box(
                        modifier = Modifier
                            .size(LOGO_BADGE_SIZE_DP.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.glassSurfaceColor)
                            .border(LOGO_BORDER_WIDTH_DP.dp, borderColor, CircleShape)
                            .padding(LOGO_INNER_PAD_DP.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.opira_logo),
                            contentDescription = "Opira Logo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Spacer(Modifier.width(LOGO_GAP_DP.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = TITLE_LETTER_SPACING_SP.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        navigationIcon = {
            if (showBack && onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(start = BACK_BUTTON_PAD_DP.dp)
                        .size(BACK_BUTTON_SIZE_DP.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.glassSurfaceColor)
                        .border(BACK_BORDER_WIDTH_DP.dp, borderColor, CircleShape),
                ) {
                    Icon(
                        imageVector = FeatherIcons.ArrowLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(BACK_ICON_SIZE_DP.dp),
                    )
                }
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 4.dp),
            ) {
                // Messages action with badge
                if (username != null && onMessagesClick != null) {
                    IconButton(
                        onClick = onMessagesClick,
                        modifier = Modifier
                            .size(ACTION_BUTTON_SIZE_DP.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.glassSurfaceColor)
                            .border(ACTION_BORDER_WIDTH_DP.dp, borderColor, CircleShape),
                    ) {
                        BadgedBox(badge = {
                            if (unreadMessagesCount > 0) {
                                Badge(
                                    containerColor = OpiraBrandColors.VioletAccent,
                                    contentColor = Color.White,
                                ) {
                                    Text(
                                        if (unreadMessagesCount > THRESHOLD) "99+" else unreadMessagesCount.toString()
                                    )
                                }
                            }
                        }) {
                            Icon(
                                FeatherIcons.MessageCircle,
                                contentDescription = "Messages",
                                modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Spacer(Modifier.width(ACTIONS_GAP_DP.dp))
                }

                // Notifications action with badge
                if (onNotificationsClick != null) {
                    IconButton(
                        onClick = onNotificationsClick,
                        modifier = Modifier
                            .size(ACTION_BUTTON_SIZE_DP.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.glassSurfaceColor)
                            .border(ACTION_BORDER_WIDTH_DP.dp, borderColor, CircleShape),
                    ) {
                        BadgedBox(badge = {
                            if (unreadNotificationsCount > 0) {
                                Badge(
                                    containerColor = OpiraBrandColors.VioletAccent,
                                    contentColor = Color.White,
                                ) {
                                    Text(
                                        if (unreadNotificationsCount > THRESHOLD) {
                                            "99+"
                                        } else {
                                            unreadNotificationsCount.toString()
                                        }
                                    )
                                }
                            }
                        }) {
                            Icon(
                                imageVector = FeatherIcons.Bell,
                                contentDescription = "Notifications",
                                modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Spacer(Modifier.width(ACTIONS_GAP_DP.dp))
                }

                // Interactive User Avatar Chip or Guest Sign In Button
                if (username != null) {
                    val initial = username.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
                    val avatarClickModifier = if (onProfileClick != null) {
                        Modifier.clickable(onClick = onProfileClick)
                    } else {
                        Modifier
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(AVATAR_CHIP_RADIUS_DP.dp))
                            .background(MaterialTheme.glassSurfaceColor)
                            .border(
                                AVATAR_BORDER_WIDTH_DP.dp,
                                borderColor,
                                RoundedCornerShape(AVATAR_CHIP_RADIUS_DP.dp),
                            )
                            .then(avatarClickModifier)
                            .padding(
                                horizontal = AVATAR_PAD_HORIZ_DP.dp,
                                vertical = AVATAR_PAD_VERT_DP.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(AVATAR_CIRCLE_SIZE_DP.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.brandGradient),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                        Spacer(Modifier.width(AVATAR_GAP_DP.dp))
                        Text(
                            text = username,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    FilledTonalButton(
                        onClick = onLogin,
                        shape = RoundedCornerShape(LOGIN_BUTTON_RADIUS_DP.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        border = BorderStroke(LOGIN_BORDER_WIDTH_DP.dp, borderColor),
                        contentPadding = PaddingValues(horizontal = LOGIN_PAD_HORIZ_DP.dp, vertical = 0.dp),
                        modifier = Modifier.height(LOGIN_BUTTON_HEIGHT_DP.dp),
                    ) {
                        Icon(
                            imageVector = FeatherIcons.LogIn,
                            contentDescription = null,
                            modifier = Modifier.size(LOGIN_ICON_SIZE_DP.dp),
                        )
                        Spacer(Modifier.width(LOGIN_GAP_DP.dp))
                        Text(
                            text = "Sign In",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.glassSurfaceColor,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

/**
 * Polished glassmorphic Top App Bar for detail and sub-screens.
 * Features a frosted glass circular back button, title, and customizable trailing actions slot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpiraDetailTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    val borderColor = MaterialTheme.glassBorderColor

    TopAppBar(
        modifier = modifier.drawBehind {
            drawLine(
                color = borderColor,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx(),
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = TITLE_LETTER_SPACING_SP.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .padding(start = BACK_BUTTON_PAD_DP.dp)
                    .size(BACK_BUTTON_SIZE_DP.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.glassSurfaceColor)
                    .border(BACK_BORDER_WIDTH_DP.dp, borderColor, CircleShape),
            ) {
                Icon(
                    imageVector = FeatherIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(BACK_ICON_SIZE_DP.dp),
                )
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.glassSurfaceColor,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

/**
 * Reusable frosted glass circular icon button for top bar actions.
 */
@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val borderColor = MaterialTheme.glassBorderColor
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(ACTION_BUTTON_SIZE_DP.dp)
            .clip(CircleShape)
            .background(MaterialTheme.glassSurfaceColor)
            .border(ACTION_BORDER_WIDTH_DP.dp, borderColor, CircleShape),
    ) {
        content()
    }
}

/**
 * Reusable frosted glass circular icon button accepting an [ImageVector].
 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
) {
    GlassIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(ACTION_ICON_SIZE_DP.dp),
        )
    }
}


