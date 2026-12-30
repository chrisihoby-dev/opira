package org.opira.mobile.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import compose.icons.FeatherIcons
import compose.icons.feathericons.Edit2
import compose.icons.feathericons.User
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.bannerGradient
import org.opira.mobile.theme.glassBorderColor

private const val CARD_BORDER_DP = 1
private const val CARD_ELEVATION_DP = 2
private const val CARD_PRESSED_ELEVATION_DP = 4
private const val ICON_TINT_ALPHA = 0.85f
private const val HERO_RADIUS_DP = 24
private const val AVATAR_SIZE_DP = 96
private const val AVATAR_BORDER_DP = 3
private const val AVATAR_BORDER_ALPHA = 0.65f
private const val SCRIM_ALPHA = 0.35f
private const val SUBTITLE_WHITE_ALPHA = 0.85f
private const val BADGE_WHITE_ALPHA = 0.2f

/**
 * Glassmorphic profile hero header matching the web frontend user profile & edit user cover banner.
 */
@Composable
fun ProfileGlassHeroHeader(
    avatarModel: Any?,
    displayName: String,
    subtitle: String,
    roleBadge: String? = null,
    onAvatarClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HERO_RADIUS_DP.dp))
            .background(MaterialTheme.bannerGradient)
            .border(
                CARD_BORDER_DP.dp,
                Color.White.copy(alpha = AVATAR_BORDER_ALPHA),
                RoundedCornerShape(HERO_RADIUS_DP.dp),
            )
            .padding(Dimens.lg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val avatarModifier = Modifier
                .size(AVATAR_SIZE_DP.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(AVATAR_BORDER_DP.dp, Color.White.copy(alpha = AVATAR_BORDER_ALPHA), CircleShape)
                .let { base ->
                    if (onAvatarClick != null) base.clickable(role = Role.Button, onClick = onAvatarClick) else base
                }

            Box(
                modifier = avatarModifier,
                contentAlignment = Alignment.Center,
            ) {
                if (avatarModel != null) {
                    AsyncImage(
                        model = avatarModel,
                        contentDescription = "Profile picture".takeIf { onAvatarClick == null },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = FeatherIcons.User,
                        contentDescription = null,
                        modifier = Modifier.size(Dimens.iconSizeLarge),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }

                if (onAvatarClick != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = SCRIM_ALPHA)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FeatherIcons.Edit2,
                            contentDescription = "Change the profile picture",
                            tint = Color.White,
                            modifier = Modifier.size(Dimens.iconSizeMedium),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(Dimens.sm))

            Text(
                text = displayName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = SUBTITLE_WHITE_ALPHA),
            )

            if (!roleBadge.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(Dimens.xs))
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(Color.White.copy(alpha = BADGE_WHITE_ALPHA))
                        .padding(horizontal = Dimens.sm, vertical = Dimens.xxs),
                ) {
                    Text(
                        text = roleBadge.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/**
 * A themed glassmorphic section for displaying a group of related information.
 */
@Composable
fun InfoSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = Dimens.xxs, bottom = Dimens.xs)
                .semantics { heading() },
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(CARD_BORDER_DP.dp, MaterialTheme.glassBorderColor),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            elevation = CardDefaults.cardElevation(
                defaultElevation = CARD_ELEVATION_DP.dp,
                pressedElevation = CARD_PRESSED_ELEVATION_DP.dp,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.md),
                verticalArrangement = Arrangement.spacedBy(Dimens.md),
            ) {
                content()
            }
        }
    }
}

/**
 * A single row of information with an icon, label, and value, read as one line by a screen reader.
 */
@Composable
fun InfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(Dimens.iconSizeSmall),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = ICON_TINT_ALPHA),
        )
        Spacer(modifier = Modifier.width(Dimens.md))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
