package org.opira.mobile.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val LightColors = LightPalette.toColorScheme(inverse = DarkPalette)
private val DarkColors = DarkPalette.toColorScheme(inverse = LightPalette)

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSpacing provides Dimens,
        LocalDarkTheme provides darkTheme,
        LocalPalette provides if (darkTheme) DarkPalette else LightPalette,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = AppShapes,
            typography = rememberAppTypography(),
            content = content,
        )
    }
}
