package org.opira.mobile.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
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

private const val GLASS_SURFACE_ALPHA = 0.94f
private const val BANNER_SHADE_ALPHA = 0.22f
private const val BANNER_LINE_ALPHA = 0.55f

/**
 * The colours of one theme, with the same values as `webApp/src/styles.css`. This file is the only place of the mobile
 * app that writes a brand colour. Blue is for actions, teal is an accent, green only means available or success.
 */
@Immutable
data class OpiraPalette(
    val page: Color,
    val card: Color,
    val raised: Color,
    val soft: Color,
    val border: Color,
    val outline: Color,
    val text: Color,
    val textSecondary: Color,
    val muted: Color,
    val action: Color,
    val onAction: Color,
    val actionSoft: Color,
    val onActionSoft: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val banner: List<Color>,
)

val LightPalette = OpiraPalette(
    page = Color(0xFFF2F8F9),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFFFFFFF),
    soft = Color(0xFFE5EFF2),
    border = Color(0xFFD2DFE4),
    outline = Color(0xFF68818D),
    text = Color(0xFF0F172A),
    textSecondary = Color(0xFF334155),
    muted = Color(0xFF475569),
    action = Color(0xFF0F55A8),
    onAction = Color(0xFFFFFFFF),
    actionSoft = Color(0xFFE0ECFA),
    onActionSoft = Color(0xFF0B4386),
    accent = Color(0xFF0B746B),
    accentSoft = Color(0xFFD8F0EC),
    onAccentSoft = Color(0xFF0A5F58),
    success = Color(0xFF146C34),
    successSoft = Color(0xFFE2F4E8),
    warning = Color(0xFF9A4806),
    warningSoft = Color(0xFFFDF0D9),
    danger = Color(0xFFB91C1C),
    dangerSoft = Color(0xFFFDEAEA),
    banner = listOf(Color(0xFF0B3B78), Color(0xFF0F55A8), Color(0xFF0B746B)),
)

val DarkPalette = OpiraPalette(
    page = Color(0xFF07131C),
    card = Color(0xFF0D1F2B),
    raised = Color(0xFF132B39),
    soft = Color(0xFF1A3442),
    border = Color(0xFF24404E),
    outline = Color(0xFF6F8D9B),
    text = Color(0xFFE2E8F0),
    textSecondary = Color(0xFFCBD5E1),
    muted = Color(0xFFA3B1C4),
    action = Color(0xFF85BDFF),
    onAction = Color(0xFF07131C),
    actionSoft = Color(0xFF15334F),
    onActionSoft = Color(0xFFB5DAFF),
    accent = Color(0xFF5CE0C6),
    accentSoft = Color(0xFF0F3836),
    onAccentSoft = Color(0xFF7EEAD4),
    success = Color(0xFF5FDC83),
    successSoft = Color(0xFF11351F),
    warning = Color(0xFFFBBF24),
    warningSoft = Color(0xFF3A2C0B),
    danger = Color(0xFFFF9F97),
    dangerSoft = Color(0xFF43191B),
    banner = listOf(Color(0xFF0A2C57), Color(0xFF0F4A8F), Color(0xFF0B5F59)),
)

/**
 * The palette as Material's colour scheme. Every slot is set: Material fills the ones left out with its own purple.
 * [inverse] is the other theme's palette, which Material uses for messages drawn against the theme.
 */
fun OpiraPalette.toColorScheme(inverse: OpiraPalette): ColorScheme = lightColorScheme(
    primary = action,
    onPrimary = onAction,
    primaryContainer = actionSoft,
    onPrimaryContainer = onActionSoft,
    inversePrimary = inverse.action,
    secondary = accent,
    onSecondary = onAction,
    secondaryContainer = accentSoft,
    onSecondaryContainer = onAccentSoft,
    tertiary = accent,
    onTertiary = onAction,
    tertiaryContainer = accentSoft,
    onTertiaryContainer = onAccentSoft,
    background = page,
    onBackground = text,
    surface = page,
    onSurface = text,
    surfaceVariant = soft,
    onSurfaceVariant = muted,
    surfaceTint = action,
    inverseSurface = inverse.raised,
    inverseOnSurface = inverse.text,
    error = danger,
    onError = onAction,
    errorContainer = dangerSoft,
    onErrorContainer = danger,
    outline = outline,
    outlineVariant = border,
    scrim = Color.Black,
    surfaceBright = raised,
    surfaceContainer = card,
    surfaceContainerHigh = raised,
    surfaceContainerHighest = soft,
    surfaceContainerLow = card,
    surfaceContainerLowest = card,
    surfaceDim = soft,
    primaryFixed = actionSoft,
    primaryFixedDim = actionSoft,
    onPrimaryFixed = onActionSoft,
    onPrimaryFixedVariant = onActionSoft,
    secondaryFixed = accentSoft,
    secondaryFixedDim = accentSoft,
    onSecondaryFixed = onAccentSoft,
    onSecondaryFixedVariant = onAccentSoft,
    tertiaryFixed = accentSoft,
    tertiaryFixedDim = accentSoft,
    onTertiaryFixed = onAccentSoft,
    onTertiaryFixedVariant = onAccentSoft,
)

// The palette of the theme the app shows, for the colours Material has no slot for. Read it through the getters below.
val LocalPalette = staticCompositionLocalOf { LightPalette }

val MaterialTheme.successColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.success

val MaterialTheme.successContainerColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.successSoft

val MaterialTheme.warningColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.warning

val MaterialTheme.warningContainerColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.warningSoft

// Bars and round buttons that content scrolls under. Cards use colorScheme.surfaceContainer, which is opaque: a shadow
// shows through a translucent card.
val MaterialTheme.glassSurfaceColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.raised.copy(alpha = GLASS_SURFACE_ALPHA)

val MaterialTheme.glassBorderColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.border

// The background of the home and profile banners. White text is readable on all of it, in both themes.
val MaterialTheme.bannerGradient: Brush
    @Composable
    @ReadOnlyComposable
    get() = Brush.linearGradient(colors = LocalPalette.current.banner)

// Text and icons on the banner, the shade of a pill and its outline: the same in both themes.
val MaterialTheme.bannerContentColor: Color
    get() = Color.White

val MaterialTheme.bannerShadeColor: Color
    get() = DarkPalette.page.copy(alpha = BANNER_SHADE_ALPHA)

val MaterialTheme.bannerLineColor: Color
    get() = Color.White.copy(alpha = BANNER_LINE_ALPHA)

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
    /** The smallest side of what a finger touches. */
    val touchTarget = 48.dp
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
    get() = LocalPalette.current.action.copy(alpha = AMBIENT_SHADOW_ALPHA)

val MaterialTheme.dockSpotShadowColor: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalPalette.current.action.copy(alpha = SPOT_SHADOW_ALPHA)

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
