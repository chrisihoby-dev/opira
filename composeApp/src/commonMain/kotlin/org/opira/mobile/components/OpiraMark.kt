package org.opira.mobile.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.opira_logo_dark
import opira.composeapp.generated.resources.opira_logo_light
import opira.composeapp.generated.resources.opira_mark_dark
import opira.composeapp.generated.resources.opira_mark_light
import org.jetbrains.compose.resources.painterResource
import org.opira.mobile.theme.LocalDarkTheme

/**
 * The Opira mark, in the version drawn for the app's own theme, which may differ from the phone's. It always stands beside
 * a title, so a screen reader passes over it.
 */
@Composable
fun OpiraMark(modifier: Modifier = Modifier) {
    val mark = if (LocalDarkTheme.current) Res.drawable.opira_mark_dark else Res.drawable.opira_mark_light
    Image(
        painter = painterResource(mark),
        contentDescription = null,
        modifier = modifier,
    )
}

/** The Opira mark followed by the other letters of the name, in the version drawn for the app's own theme. */
@Composable
fun OpiraLogo(modifier: Modifier = Modifier) {
    val logo = if (LocalDarkTheme.current) Res.drawable.opira_logo_dark else Res.drawable.opira_logo_light
    Image(
        painter = painterResource(logo),
        contentDescription = "Opira",
        modifier = modifier,
    )
}
