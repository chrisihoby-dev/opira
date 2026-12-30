package org.opira.mobile.platform

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat

@Composable
actual fun SystemBarIcons(darkTheme: Boolean) {
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(window, darkTheme) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !darkTheme
        bars.isAppearanceLightNavigationBars = !darkTheme
    }
}
