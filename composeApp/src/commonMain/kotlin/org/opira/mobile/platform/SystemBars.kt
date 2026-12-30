package org.opira.mobile.platform

import androidx.compose.runtime.Composable

/**
 * Draws the icons of the phone's status and navigation bars dark on the light theme and light on the dark one. The app's
 * theme can differ from the phone's, and the phone only knows its own.
 */
@Composable
expect fun SystemBarIcons(darkTheme: Boolean)
