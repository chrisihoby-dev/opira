package org.opira.mobile.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.plus_jakarta_sans_bold
import opira.composeapp.generated.resources.plus_jakarta_sans_extrabold
import opira.composeapp.generated.resources.plus_jakarta_sans_medium
import opira.composeapp.generated.resources.plus_jakarta_sans_regular
import opira.composeapp.generated.resources.plus_jakarta_sans_semibold
import org.jetbrains.compose.resources.Font

private const val SUCCESS_COLOR_LIGHT = 0xFF059669
private val SuccessColorLight = Color(SUCCESS_COLOR_LIGHT)

private const val SUCCESS_COLOR_DARK = 0xFF10B981
private val SuccessColorDark = Color(SUCCESS_COLOR_DARK)

private const val WARNING_COLOR_LIGHT = 0xFFFF9800
private val WarningColorLight = Color(WARNING_COLOR_LIGHT)

private const val WARNING_COLOR_DARK = 0xFFFFB74D
private val WarningColorDark = Color(WARNING_COLOR_DARK)

private const val INDIGO_PRIMARY_HEX = 0xFF4F46E5
private const val INDIGO_LIGHT_HEX = 0xFF6366F1
private const val VIOLET_ACCENT_HEX = 0xFF8B5CF6
private const val CYAN_ACCENT_HEX = 0xFF0EA5E9
private const val DEEP_SLATE_HEX = 0xFF1E1B4B

private const val GLASS_SURFACE_ALPHA_LIGHT = 0.88f
private const val GLASS_SURFACE_ALPHA_DARK = 0.78f
private const val GLASS_BORDER_ALPHA_LIGHT = 0.35f
private const val GLASS_BORDER_ALPHA_DARK = 0.22f

object OpiraBrandColors {
    val IndigoPrimary = Color(INDIGO_PRIMARY_HEX)
    val IndigoLight = Color(INDIGO_LIGHT_HEX)
    val VioletAccent = Color(VIOLET_ACCENT_HEX)
    val CyanAccent = Color(CYAN_ACCENT_HEX)
    val DeepSlate = Color(DEEP_SLATE_HEX)
    val EmeraldLight = SuccessColorLight
    val EmeraldDark = SuccessColorDark
}

val MaterialTheme.successColor: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) SuccessColorDark else SuccessColorLight

val MaterialTheme.warningColor: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) WarningColorDark else WarningColorLight

val MaterialTheme.glassSurfaceColor: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) {
        colorScheme.surfaceContainerHigh.copy(alpha = GLASS_SURFACE_ALPHA_DARK)
    } else {
        colorScheme.surface.copy(alpha = GLASS_SURFACE_ALPHA_LIGHT)
    }

val MaterialTheme.glassBorderColor: Color
    @Composable
    @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) {
        colorScheme.outlineVariant.copy(alpha = GLASS_BORDER_ALPHA_DARK)
    } else {
        colorScheme.outlineVariant.copy(alpha = GLASS_BORDER_ALPHA_LIGHT)
    }

val MaterialTheme.brandGradient: Brush
    @Composable
    @ReadOnlyComposable
    get() = Brush.linearGradient(
        colors = listOf(
            OpiraBrandColors.IndigoPrimary,
            OpiraBrandColors.VioletAccent,
        )
    )

val MaterialTheme.heroMeshGradient: Brush
    @Composable
    @ReadOnlyComposable
    get() = Brush.linearGradient(
        colors = listOf(
            OpiraBrandColors.DeepSlate,
            OpiraBrandColors.IndigoPrimary,
            OpiraBrandColors.VioletAccent,
        )
    )

// Spacing scale (8dp base). Use consistently across the app.
@Immutable
object Dimens {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val buttonHeight = 56.dp
    val iconSizeSmall = 20.dp
    val iconSizeMedium = 24.dp
    val iconSizeLarge = 64.dp
}

private const val DOCK_CORNER_RADIUS_DP = 28
private const val DOCK_ELEVATION_DP = 12
private const val DOCK_HEIGHT_DP = 64
private const val DOCK_PAD_HORIZ_DP = 16
private const val DOCK_PAD_BOTTOM_DP = 12
private const val DOCK_PILL_RADIUS_DP = 20
private const val DOCK_ICON_SIZE_DP = 22
private const val AMBIENT_SHADOW_ALPHA = 0.25f
private const val SPOT_SHADOW_ALPHA = 0.35f

// Floating glass dock dimension tokens.
@Immutable
object DockDimens {
    val cornerRadius = DOCK_CORNER_RADIUS_DP.dp
    val elevation = DOCK_ELEVATION_DP.dp
    val height = DOCK_HEIGHT_DP.dp
    val paddingHorizontal = DOCK_PAD_HORIZ_DP.dp
    val paddingBottom = DOCK_PAD_BOTTOM_DP.dp
    val itemPillRadius = DOCK_PILL_RADIUS_DP.dp
    val iconSize = DOCK_ICON_SIZE_DP.dp
}

val MaterialTheme.dockAmbientShadowColor: Color
    @Composable
    @ReadOnlyComposable
    get() = OpiraBrandColors.IndigoPrimary.copy(alpha = AMBIENT_SHADOW_ALPHA)

val MaterialTheme.dockSpotShadowColor: Color
    @Composable
    @ReadOnlyComposable
    get() = OpiraBrandColors.VioletAccent.copy(alpha = SPOT_SHADOW_ALPHA)

// Whether the app shows its dark theme. The user can choose one that differs from the phone's, so read this rather than
// isSystemInDarkTheme().
val LocalDarkTheme = staticCompositionLocalOf { false }

// CompositionLocal to provide spacing tokens.
val LocalSpacing = staticCompositionLocalOf { Dimens }

// App shapes: keep friendly radii and limit elevation usage elsewhere to 1–2 surfaces max.
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

// Book cover shape with physical spine curvature (tighter left spine, rounded right fore-edge).
val BookSpineShape = RoundedCornerShape(
    topStart = 4.dp,
    bottomStart = 4.dp,
    topEnd = 10.dp,
    bottomEnd = 10.dp,
)

// Plus Jakarta Sans font family loaded from KMP Compose resources.
@Composable
fun rememberAppFontFamily(): FontFamily = FontFamily(
    Font(Res.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(Res.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(Res.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(Res.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(Res.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
)

// Complete Material 3 typography hierarchy calibrated with optical negative tracking for headlines
// and comfortable reading line heights for editorial text.
fun createAppTypography(fontFamily: FontFamily? = null): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 38.sp,
        lineHeight = 46.sp,
        letterSpacing = (-1.0).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.75).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.35).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.8.sp,
    ),
)

val AppTypography: Typography = createAppTypography()

@Composable
fun rememberAppTypography(): Typography {
    val fontFamily = rememberAppFontFamily()
    return remember(fontFamily) {
        createAppTypography(fontFamily)
    }
}
