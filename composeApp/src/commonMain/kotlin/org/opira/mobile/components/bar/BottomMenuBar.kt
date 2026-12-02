package org.opira.mobile.components.bar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opira.mobile.models.AppRoute
import org.opira.mobile.theme.DockDimens
import org.opira.mobile.theme.brandGradient
import org.opira.mobile.theme.dockAmbientShadowColor
import org.opira.mobile.theme.dockSpotShadowColor
import org.opira.mobile.theme.glassBorderColor
import org.opira.mobile.theme.glassSurfaceColor

private const val ICON_ACTIVE_SCALE = 1.05f
private const val ICON_INACTIVE_SCALE = 1.0f
private const val ICON_INACTIVE_ALPHA = 0.65f
private const val ACTIVE_PILL_PAD_HORIZ_DP = 14
private const val ACTIVE_PILL_PAD_VERT_DP = 8
private const val INACTIVE_PAD_HORIZ_DP = 12
private const val INACTIVE_PAD_VERT_DP = 8
private const val DOCK_BORDER_WIDTH_DP = 1
private const val ROW_HORIZONTAL_PAD_DP = 8
private const val LABEL_SPACER_WIDTH_DP = 6

data class BottomNavigationItem(
    val title: String,
    val icon: ImageVector,
    val route: AppRoute? = null,
    val selectedIcon: ImageVector? = null,
    val requiresAuth: Boolean = false,
)

/**
 * Next-Gen Floating Glass Dock navigation bar (Option A).
 * Features a rounded translucent island floating above system navigation insets,
 * ambient brand-colored glow shadow, and animated spring capsule pill transitions with micro-labels.
 */
@Composable
fun BottomMenuBar(
    items: List<BottomNavigationItem>,
    currentRoute: String? = null,
    isAuthenticated: Boolean = true,
    modifier: Modifier = Modifier,
    onItemClick: (AppRoute) -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                horizontal = DockDimens.paddingHorizontal,
                vertical = DockDimens.paddingBottom,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(DockDimens.height)
                .shadow(
                    elevation = DockDimens.elevation,
                    shape = RoundedCornerShape(DockDimens.cornerRadius),
                    ambientColor = MaterialTheme.dockAmbientShadowColor,
                    spotColor = MaterialTheme.dockSpotShadowColor,
                    clip = false,
                ),
            shape = RoundedCornerShape(DockDimens.cornerRadius),
            color = MaterialTheme.glassSurfaceColor,
            border = BorderStroke(DOCK_BORDER_WIDTH_DP.dp, MaterialTheme.glassBorderColor),
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ROW_HORIZONTAL_PAD_DP.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val route = item.route
                    val isSelected = if (route is AppRoute) {
                        val qName = route::class.qualifiedName.orEmpty()
                        val sName = route::class.simpleName.orEmpty()
                        currentRoute?.contains(qName) == true || currentRoute?.contains(sName) == true
                    } else {
                        currentRoute == item.title
                    }
                    val isEnabled = !item.requiresAuth || isAuthenticated

                    DockNavigationItemView(
                        item = item,
                        isSelected = isSelected,
                        isEnabled = isEnabled,
                        onClick = {
                            if (route != null && isEnabled) {
                                onItemClick(route)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DockNavigationItemView(
    item: BottomNavigationItem,
    isSelected: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) ICON_ACTIVE_SCALE else ICON_INACTIVE_SCALE,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dockItemScale",
    )

    val iconColor by animateColorAsState(
        targetValue = if (!isEnabled) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        } else if (isSelected) {
            Color.White
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ICON_INACTIVE_ALPHA)
        },
        label = "dockIconColor",
    )

    val backgroundModifier = if (isSelected) {
        Modifier
            .clip(RoundedCornerShape(DockDimens.itemPillRadius))
            .background(MaterialTheme.brandGradient)
            .padding(
                horizontal = ACTIVE_PILL_PAD_HORIZ_DP.dp,
                vertical = ACTIVE_PILL_PAD_VERT_DP.dp,
            )
    } else {
        Modifier
            .clip(RoundedCornerShape(DockDimens.itemPillRadius))
            .padding(
                horizontal = INACTIVE_PAD_HORIZ_DP.dp,
                vertical = INACTIVE_PAD_VERT_DP.dp,
            )
    }

    Row(
        modifier = Modifier
            .scale(scale)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = isEnabled,
                onClick = onClick,
            )
            .then(backgroundModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (isSelected) item.selectedIcon ?: item.icon else item.icon,
            contentDescription = item.title,
            tint = iconColor,
            modifier = Modifier.size(DockDimens.iconSize),
        )

        AnimatedVisibility(
            visible = isSelected,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                expandHorizontally(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) +
                shrinkHorizontally(spring(stiffness = Spring.StiffnessMediumLow)),
        ) {
            Row {
                Spacer(modifier = Modifier.width(LABEL_SPACER_WIDTH_DP.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}
