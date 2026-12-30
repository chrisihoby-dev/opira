package org.opira.mobile.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import opira.composeapp.generated.resources.Res
import opira.composeapp.generated.resources.opira_mark_dark
import opira.composeapp.generated.resources.opira_mark_light
import org.jetbrains.compose.resources.painterResource
import org.opira.mobile.theme.LocalDarkTheme

/**
 * The Opira mark, in the version drawn for the app's own theme, which may differ from the phone's.
 */
@Composable
fun OpiraMark(modifier: Modifier = Modifier) {
    val mark = if (LocalDarkTheme.current) Res.drawable.opira_mark_dark else Res.drawable.opira_mark_light
    Image(
        painter = painterResource(mark),
        contentDescription = "Opira logo",
        modifier = modifier,
    )
}
