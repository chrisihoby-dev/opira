package org.opira.mobile.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.materialkolor.DynamicMaterialTheme
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicMaterialThemeState

// Opira Indigo primary brand seed (#4F46E5), aligned with webApp design system.
const val TINT_COLOR = 0xFF4F46E5
val SeedColor = Color(TINT_COLOR)

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val dynamicThemeState = rememberDynamicMaterialThemeState(
        isDark = darkTheme,
        style = PaletteStyle.TonalSpot,
        seedColor = SeedColor,
    )
    val typography = rememberAppTypography()

    DynamicMaterialTheme(
        state = dynamicThemeState,
        animate = true,
        typography = typography,
    ) {
        CompositionLocalProvider(
            LocalSpacing provides Dimens,
            LocalDarkTheme provides darkTheme,
        ) {
            MaterialTheme(
                shapes = AppShapes,
                typography = typography,
                content = content,
            )
        }
    }
}
