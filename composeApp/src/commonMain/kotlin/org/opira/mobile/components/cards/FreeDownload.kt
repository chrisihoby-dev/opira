package org.opira.mobile.components.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.Download
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.successColor

private const val DOWNLOAD_ICON_SIZE_DP = 14

/** Says that a book can be downloaded, in the same words on every card and tile, and on the web app. */
@Composable
fun FreeDownload(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xxs),
    ) {
        Icon(
            imageVector = FeatherIcons.Download,
            contentDescription = null,
            tint = MaterialTheme.successColor,
            modifier = Modifier.size(DOWNLOAD_ICON_SIZE_DP.dp),
        )
        Text(
            text = "Free download",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.successColor,
        )
    }
}
